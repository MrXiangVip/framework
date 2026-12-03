package com.android.os;

import com.android.util.Log;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Fresh JVM processes for desktop HotSpot, which cannot resume Java safely after raw fork. */
public final class DesktopProcess implements AutoCloseable {
    private final Map<java.lang.Process, String> children = new ConcurrentHashMap<>();
    private boolean closed;

    public DesktopProcess() {
        Runtime.getRuntime().addShutdownHook(new Thread(this::close, "desktop-process-cleanup"));
    }

    public synchronized int start(String mainClass, String... args) throws IOException {
        return startOwned("", mainClass, args);
    }

    public synchronized int startApplication(ApplicationStartInfo info) throws IOException {
        return startOwned(info.packageName, "com.android.app.ActivityThread", info.toArgs());
    }

    private int startOwned(String owner, String mainClass, String... args) throws IOException {
        if (closed) throw new IOException("Process launcher is closed");
        List<String> command = new ArrayList<>();
        File bin = new File(System.getProperty("java.home"), "bin");
        command.add(new File(bin, System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").getPath());
        // Framework only. The APK is an ActivityThread argument, never a -cp entry.
        command.add("-Djava.library.path=" + System.getProperty("java.library.path"));
        command.add("-Djava.awt.headless=true");
        for (String name : System.getProperties().stringPropertyNames()) {
            if (name.startsWith("framework.")) command.add("-D" + name + "=" + System.getProperty(name));
        }
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        // The bootstrap monitors a private pipe: even SIGKILL of the parent releases its children.
        command.add(DesktopProcess.class.getName());
        command.add(mainClass);
        Collections.addAll(command, args);
        // Keep stdin private; EOF is the parent-death signal. Console output still goes to the desktop log.
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT);
        // JAVA_TOOL_OPTIONS may specify the parent's classpath and override -cp in a fresh launcher.
        // Required properties are supplied explicitly above, so don't replay injected JVM options.
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        builder.environment().remove("_JAVA_OPTIONS");
        builder.environment().remove("JDK_JAVA_OPTIONS");
        java.lang.Process child = builder.start();
        final int pid;
        try { pid = pidOf(child); }
        catch (ReflectiveOperationException | RuntimeException | IOException e) {
            child.destroyForcibly();
            throw new IOException("Cannot obtain PID of " + mainClass, e);
        }
        children.put(child, owner);
        Thread reaper = new Thread(() -> {
            try {
                int code = child.waitFor();
                Log.d("Desktop process exited pid=" + pid + " main=" + mainClass + " status=" + code);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { children.remove(child); }
        }, "process-reaper-" + pid);
        reaper.setDaemon(true);
        reaper.start();
        Log.d("Desktop process started pid=" + pid + " main=" + mainClass);
        return pid;
    }

    /** Child bootstrap: parent death must not leave a SystemServer holding the service port. */
    public static void main(String[] args) {
        if (args.length == 0) throw new IllegalArgumentException("Missing desktop entry point");
        Thread parent = new Thread(() -> {
            try { while (System.in.read() != -1) { /* Reserved lifetime pipe; no application input. */ } }
            catch (IOException closed) { /* Parent pipe was closed. */ }
            System.exit(0);
        }, "desktop-parent-watchdog");
        parent.setDaemon(true);
        parent.start();
        RuntimeInit.findStaticMain(args[0], Arrays.copyOfRange(args, 1, args.length), null).run();
    }
    private static int pidOf(java.lang.Process child) throws ReflectiveOperationException, IOException {
        long pid;
        try {
            Method method = java.lang.Process.class.getMethod("pid");
            pid = ((Number) method.invoke(child)).longValue();
        } catch (NoSuchMethodException java8) {
            // OpenJDK 8 UNIXProcess has no public PID API. Linux is the native backend's target.
            Field field = child.getClass().getDeclaredField("pid");
            field.setAccessible(true);
            pid = ((Number) field.get(child)).longValue();
        }
        if (pid <= 0 || pid > Integer.MAX_VALUE) throw new IOException("Invalid child PID: " + pid);
        return (int) pid;
    }

    /** Only owned process objects are used; never accepts a client-supplied PID. */
    public synchronized void stopPackage(String packageName) throws IOException {
        if (packageName == null || packageName.isEmpty()) throw new IOException("Missing package name");
        List<java.lang.Process> targets = new ArrayList<>();
        for (Map.Entry<java.lang.Process, String> entry : children.entrySet())
            if (packageName.equals(entry.getValue())) targets.add(entry.getKey());
        for (java.lang.Process child : targets) child.destroy();
        awaitExit(targets, 2000);
        for (java.lang.Process child : targets) if (child.isAlive()) child.destroyForcibly();
        awaitExit(targets, 2000);
        for (java.lang.Process child : targets)
            if (child.isAlive()) throw new IOException("Application process did not exit: " + packageName);
    }

    private static void awaitExit(List<java.lang.Process> targets, long millis) throws IOException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(millis);
        try {
            for (java.lang.Process child : targets) {
                long left = deadline - System.nanoTime();
                if (left > 0) child.waitFor(left, java.util.concurrent.TimeUnit.NANOSECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping application", e);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        for (java.lang.Process child : children.keySet()) child.destroy();
        children.clear();
    }
}
