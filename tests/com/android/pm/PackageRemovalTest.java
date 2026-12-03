package com.android.pm;

import com.android.am.*;
import com.android.app.Activity;
import com.android.os.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** Isolated installation roots, real child JVMs and local AMS/Zygote sockets. */
public final class PackageRemovalTest {
    interface Checked { void run() throws Exception; }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void fails(Checked work, String message) throws Exception {
        try { work.run(); } catch (IllegalArgumentException | IllegalStateException expected) { return; }
        throw new AssertionError(message);
    }
    static String component(Class<?> type) { return type.getName(); }
    static Path install(Path root, String location, String name, Class<?> type, boolean home) throws Exception {
        Path directory = root.resolve(location).resolve(name); Files.createDirectories(directory);
        String manifest = "<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test." + name
                + "'><application android:label='" + name + "'><activity android:name='" + type.getName()
                + "' android:exported='true'><intent-filter><action android:name='android.intent.action.MAIN'/>"
                + "<category android:name='android.intent.category." + (home ? "HOME" : "LAUNCHER")
                + "'/></intent-filter></activity></application></manifest>";
        Path apk = directory.resolve("base.apk");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml")); zip.write(manifest.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
        return directory;
    }
    static PackageManagerService scan(Path root) { return new PackageManagerService(root.toFile(), false, false); }
    static void unitTests() throws Exception {
        Path root = Files.createTempDirectory("package-removal-state-");
        Path sys = install(root, "system/app", "system", ChildSystem.class, false);
        Path user = install(root, "data/app", "user", ChildUser.class, false);
        install(root, "system/priv-app", "privileged", ChildProtected.class, false);
        install(root, "system/app", "home", ChildHome.class, true);
        Path external = Files.createTempDirectory("package-removal-external-");
        Path sentinel = external.resolve("keep"); Files.write(sentinel, new byte[]{1});
        Files.createSymbolicLink(user.resolve("external"), external);
        PackageManagerService pm = scan(root);
        check(pm.getLauncherActivities().stream().anyMatch(e -> e.packageName.equals("test.system") && e.systemApp), "System metadata");
        fails(() -> pm.changeApplication("test.home", "disable", n -> {}), "HOME protected");
        fails(() -> pm.changeApplication("test.privileged", "delete", n -> {}), "Privileged protected");
        fails(() -> pm.changeApplication("test.system", "delete", n -> {}), "System code cannot be deleted");
        fails(() -> pm.changeApplication("test.user", "delete", n -> { throw new IllegalStateException("stop failed"); }), "Stop failure surfaced");
        check(Files.exists(user) && pm.getPackageForActivity(component(ChildUser.class)) != null, "Stop failure preserves package and enabled state");
        pm.changeApplication("test.system", "disable", n -> check(n.equals("test.system"), "Stop target"));
        check(Files.exists(sys) && pm.getPackageForActivity(component(ChildSystem.class)) == null, "Disable retains files and rejects explicit launch");
        check(pm.getDisabledApplications().size() == 1 && pm.queryIntentActivities(PackageManagerService.ACTION_MAIN, PackageManagerService.CATEGORY_LAUNCHER).size() == 2, "Disabled filtered from discovery");
        PackageManagerService rebooted = scan(root);
        check(rebooted.getPackageForActivity(component(ChildSystem.class)) == null, "Disabled survives restart");
        rebooted.changeApplication("test.system", "enable", n -> { throw new AssertionError("Enable must not stop processes"); });
        check(scan(root).getPackageForActivity(component(ChildSystem.class)) != null, "Enable persists");
        rebooted.changeApplication("test.user", "delete", n -> {});
        check(!Files.exists(user) && Files.exists(sentinel) && rebooted.getPackageInfo("test.user") == null, "Delete does not follow internal symlinks");
        check(scan(root).getPackageInfo("test.user") == null, "Deletion survives restart");

        // Directory symlink installations resolve outside data/app and must never be removed.
        Path outsidePackage = install(external, "app", "outside", ChildUser.class, false);
        Files.createSymbolicLink(root.resolve("data/app/alias"), outsidePackage);
        PackageManagerService aliases = scan(root);
        fails(() -> aliases.changeApplication("test.outside", "delete", n -> {}), "Outside install rejected");
        check(Files.exists(outsidePackage), "Outside package untouched");

        Path failureRoot = Files.createTempDirectory("package-removal-save-");
        Path saved = install(failureRoot, "data/app", "save", ChildUser.class, false);
        PackageManagerService failure = scan(failureRoot);
        Files.write(failureRoot.resolve("data/system"), new byte[]{1});
        fails(() -> failure.changeApplication("test.save", "delete", n -> {}), "Save failure reported");
        check(Files.exists(saved) && failure.getPackageForActivity(component(ChildUser.class)) != null, "Save failure does not move installation");

        // Simulate restart after an atomic quarantine rename, including a link to an outside file.
        Path recovery = Files.createTempDirectory("package-removal-recovery-");
        Path original = install(recovery, "data/app", "old", ChildUser.class, false);
        Files.createSymbolicLink(original.resolve("keep-link"), sentinel);
        String token = ".removed-" + UUID.randomUUID();
        Files.move(original, original.resolveSibling(token));
        Properties state = new Properties(); state.setProperty("disabled.test.old", "true");
        state.setProperty("trash." + token, "test.old"); state.setProperty("source." + token, "old"); state.setProperty("prior." + token, "false");
        Files.createDirectories(recovery.resolve("data/system"));
        try (OutputStream out = Files.newOutputStream(recovery.resolve("data/system/packages.properties"))) { state.store(out, "test"); }
        install(recovery, "data/app", "old", ChildUser.class, false);
        PackageManagerService recovered = scan(recovery);
        check(!Files.exists(original.resolveSibling(token)) && Files.exists(sentinel), "Quarantine cleanup recovers safely");
        check(recovered.getPackageForActivity(component(ChildUser.class)) != null, "Replacement installation is retained and enabled");
        try (InputStream in = Files.newInputStream(recovery.resolve("data/system/packages.properties"))) { state.clear(); state.load(in); }
        check(state.isEmpty(), "Recovery clears completed journal");

        // Crash before rename: the untouched installation must remain launchable after recovery.
        String pending = ".removed-" + UUID.randomUUID();
        state.setProperty("disabled.test.old", "true"); state.setProperty("trash." + pending, "test.old");
        state.setProperty("source." + pending, "old"); state.setProperty("prior." + pending, "false");
        try (OutputStream out = Files.newOutputStream(recovery.resolve("data/system/packages.properties"))) { state.store(out, "test"); }
        check(scan(recovery).getPackageForActivity(component(ChildUser.class)) != null, "Before-rename crash restores enabled state");

        // Simulate a rename failure after validation; the persistent disabled marker must roll back.
        Path moving = Files.createTempDirectory("package-removal-move-");
        Path moveSource = install(moving, "data/app", "move", ChildUser.class, false);
        PackageManagerService moveFailure = scan(moving);
        fails(() -> moveFailure.changeApplication("test.move", "delete", n -> {
            check(moveFailure.getPackageForActivity(component(ChildUser.class)) == null, "Changing package cannot resolve");
            try { Files.move(moveSource, moveSource.resolveSibling(".temporarily-missing")); }
            catch (IOException e) { throw new IllegalStateException(e); }
        }), "Rename failure reported");
        Properties rolledBack = new Properties();
        try (InputStream in = Files.newInputStream(moving.resolve("data/system/packages.properties"))) { rolledBack.load(in); }
        check(rolledBack.isEmpty(), "Failed rename rolls back durable flags and journal");
        System.out.println("PASS: package types/protection, disable/enable persistence, failed stop/save, bounded paths, symlink-safe deletion and recovery");
    }

    static int freePort() throws IOException { try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { return s.getLocalPort(); } }
    static void await(java.util.function.BooleanSupplier condition, String message) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) { if (System.nanoTime() > end) throw new AssertionError(message); Thread.sleep(20); }
    }
    static boolean alive(int pid) { return Files.exists(Paths.get("/proc/" + pid)); }
    static Set<Integer> ready(Path directory) throws IOException {
        Set<Integer> result = new HashSet<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) { for (Path file : files) result.add(Integer.parseInt(file.getFileName().toString())); }
        return result;
    }
    static void integration() throws Exception {
        Path root = Files.createTempDirectory("package-removal-ipc-");
        Path a = install(root, "data/app", "a", ChildUser.class, false);
        install(root, "system/app", "b", ChildSystem.class, false);
        Path ready = Files.createDirectories(root.resolve("ready"));
        System.setProperty("framework.test.ready", ready.toString());
        System.setProperty("framework.zygote.port", Integer.toString(freePort()));
        System.setProperty("framework.ams.port", Integer.toString(freePort()));
        ZygoteServer zygote = new ZygoteServer(); zygote.registerServerSocketFromEnv("test");
        Thread server = new Thread(() -> zygote.runSelectLoop(""), "test-zygote"); server.setDaemon(true); server.start();
        try (ActivityManagerService ams = new ActivityManagerService()) {
            ams.setPackageManagerService(scan(root)); ams.systemReady();
            ActivityManagerClient.startActivity(component(ChildUser.class));
            ActivityManagerClient.startActivity(component(ChildUser.class));
            await(() -> { try { return ready(ready).size() == 2; } catch (IOException e) { return false; } }, "Two user instances start");
            Set<Integer> users = ready(ready);
            ActivityManagerClient.startActivity(component(ChildSystem.class));
            await(() -> { try { return ready(ready).size() == 3; } catch (IOException e) { return false; } }, "System instance starts");
            Set<Integer> system = ready(ready); system.removeAll(users); int b = system.iterator().next();
            ActivityManagerClient.removeApplication("test.a");
            check(users.stream().noneMatch(PackageRemovalTest::alive) && alive(b), "Delete stops all target instances but preserves other package");
            check(!Files.exists(a), "IPC removes user installation");
            fails(() -> ActivityManagerClient.startActivity(component(ChildUser.class)), "Deleted component cannot restart");
            ActivityManagerClient.disableApplication("test.b");
            check(!alive(b) && ActivityManagerClient.getDisabledApplications().size() == 1, "IPC disable stops instance and lists recovery entry");
            fails(() -> ActivityManagerClient.startActivity(component(ChildSystem.class)), "Disabled component cannot start");
            ActivityManagerClient.enableApplication("test.b");
            check(ActivityManagerClient.getDisabledApplications().isEmpty() && ActivityManagerClient.getLauncherActivities().size() == 1, "IPC enable restores entry");
            System.out.println("PASS: real AMS/Zygote IPC, two owned JVMs stopped selectively, delete, disable, enable and rejected starts");
        } finally { zygote.closeServerSocket(); server.join(5000); }
    }

    public static class ChildUser extends Activity {
        @Override protected void onCreate() {
            try {
                String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
                Files.write(Paths.get(System.getProperty("framework.test.ready"), pid), new byte[]{1});
                for (;;) Thread.sleep(1000);
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
    }
    public static class ChildSystem extends ChildUser {}
    public static class ChildProtected extends ChildUser {}
    public static class ChildHome extends ChildUser {}

    public static void main(String[] args) throws Exception { unitTests(); if (args.length > 0) integration(); }
}
