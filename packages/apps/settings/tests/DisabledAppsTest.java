package com.packages.settings;

import com.android.os.*;
import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Real Settings UI and AMS wire protocol, with controlled server failures. */
public final class DisabledAppsTest {
    static SettingsView view;
    static com.packages.launcher.Launcher launcher;
    static ViewRootImpl root;
    static ServerSocket server;
    static String driver;
    static int stage;
    static volatile int queries, attempts;
    static volatile boolean enabled;
    static long deadline;
    static Path directory;
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static void click(String id) throws Exception {
        View child = view.findViewById(id);
        check(child != null && child.getWidth() > 0, "Visible control: " + id);
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        check(new ProcessBuilder(driver, pid, "1", "" + (child.getLeft() + child.getWidth()/2),
                "" + (child.getTop() + child.getHeight()/2), "0").inheritIO().start().waitFor() == 0, "X11 click");
    }
    static void screenshot(String name) throws Exception {
        ImageIO.write(ViewRootImpl.renderToImage(view, 640, 800), "png", new File("out/settings-tests/" + name + ".png"));
    }
    static void tick() throws Exception {
        check(System.nanoTime() < deadline, "Timeout at " + stage);
        if (view.isBusy()) return;
        switch (stage) {
            case 0: click("disabled_apps"); break;
            case 1: if (queries == 0) return; check(view.getRowName(0).equals("示例日历"), "Disabled metadata"); screenshot("disabled-apps"); click("enable"); break;
            case 2: check(attempts == 0 && view.getStatus().contains("请先选择"), "No enable without selection"); click("row_0"); break;
            case 3: click("enable"); break;
            case 4: if (attempts == 0) return; check(view.getStatus().contains("Error:") && view.getRowName(0).equals("示例日历"), "Rejected enable keeps row and reports error"); click("enable"); break;
            case 5: if (!enabled || launcher.findViewById("test.Calendar") == null) return; check(view.getRowName(0).isEmpty() && view.getStatus().contains("已重新启用"), "Successful enable reloads list"); screenshot("restored-apps");
                launcher.performDestroy(); view.close(); root.close(); server.close();
                break;
            case 6:
                for (Thread thread : Thread.getAllStackTraces().keySet()) if (thread.isAlive() && thread.getName().equals("launcher-layout")) return;
                try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
                    for (Path path : (Iterable<Path>) paths.sorted(java.util.Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
                }
                System.out.println("PASS: Settings disabled list, no selection, AMS enable rejection/retry, success, empty state and automatic desktop update through X11"); System.exit(0); break;
        }
        stage++;
    }
    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper(); driver = args[0];
        directory = Files.createTempDirectory("settings-disabled-test-");
        System.setProperty("framework.wallpaper.file", directory.resolve("wallpaper.properties").toString());
        System.setProperty("framework.settings.file", directory.resolve("settings.properties").toString());
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        System.setProperty("framework.ams.port", "" + server.getLocalPort());
        Thread worker = new Thread(() -> {
            try {
                while (!server.isClosed()) try (Socket socket = server.accept()) {
                    DataInputStream in = new DataInputStream(socket.getInputStream()); DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                    int operation = in.readInt();
                    if (operation == 2) {
                        out.writeInt(0); out.writeInt(enabled ? 1 : 0);
                        if (enabled) new LauncherActivityInfo("test.calendar", "test.Calendar", "示例日历", "", "unused", true, false).writeTo(out);
                    } else if (operation == 4) {
                        queries++; out.writeInt(0); out.writeInt(enabled ? 0 : 1);
                        if (!enabled) new LauncherActivityInfo("test.calendar", "test.Calendar", "示例日历", "", "unused", true, false).writeTo(out);
                    } else if (operation == 3) {
                        check(in.readUTF().equals("test.calendar") && in.readUTF().equals("enable"), "Enable target and operation");
                        if (++attempts == 1) { out.writeInt(1); out.writeUTF("测试拒绝，请重试"); }
                        else { enabled = true; out.writeInt(0); }
                    } else throw new AssertionError("Unexpected AMS request");
                    out.flush();
                }
            } catch (SocketException closed) { if (!server.isClosed()) throw new RuntimeException(closed); }
            catch (Exception error) { throw new RuntimeException(error); }
        }); worker.setDaemon(true); worker.start();
        System.setProperty("framework.launcher.layout", directory.resolve("layout.properties").toString());
        launcher = new com.packages.launcher.Launcher() {
            private final com.android.res.Resources resources = new com.android.res.Resources();
            @Override public com.android.res.Resources getResources() { return resources; }
        };
        launcher.attach(null, null, null, null); launcher.performCreate();
        view = new SettingsView(null, null); root = new ViewRootImpl(null, 0);
        root.setView(view, new WindowManager.LayoutParams(640, 800), null, 0);
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        Handler handler = new Handler(message -> { try { tick(); } catch (Throwable error) { error.printStackTrace(); System.exit(1); } return true; });
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(() -> handler.sendMessage(handler.obtainMessage(0, null)), 300, 200, TimeUnit.MILLISECONDS);
        Looper.loop();
    }
}
