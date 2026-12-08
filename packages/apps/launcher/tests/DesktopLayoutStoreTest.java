package com.packages.launcher;

import com.android.pm.LauncherActivityInfo;
import java.nio.file.*;
import java.util.*;
import java.io.*;

public final class DesktopLayoutStoreTest {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static List<LauncherActivityInfo> apps(int count) {
        List<LauncherActivityInfo> apps = new ArrayList<>();
        for (int i = 0; i < count; i++) apps.add(new LauncherActivityInfo("test.package", "test.Activity" + i, "应用" + i, "", "unused"));
        return apps;
    }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("launcher-layout-test-");
        try {
            Path file = dir.resolve("layout.properties"); DesktopLayoutStore store = new DesktopLayoutStore(file);
            DesktopLayout layout = store.load(); layout.reconcile(apps(12));
            check(layout.order().size() == 12 && layout.dock().size() == 6, "Default layout");
            layout.drop("test.Activity0", false, false, 9);
            check(layout.order().get(9).equals("test.Activity0") && layout.order().get(0).equals("test.Activity1"), "Cross-page insertion shifts neighbors");
            layout.drop("test.Activity0", true, false, 0);
            check(!layout.dock().contains("test.Activity0") && layout.order().contains("test.Activity0"), "Unpin retains app");
            layout.drop("test.Activity11", false, true, 2);
            check(layout.dock().get(2).equals("test.Activity11"), "Pin at chosen position");
            try { layout.drop("test.Activity10", false, true, 0, 6); throw new AssertionError("Full Dock accepted"); }
            catch (IllegalStateException expected) {}
            layout.drop("test.Activity10", false, true, 6, 13);
            check(layout.dock().size() == 7, "Width capacity allows seventh shortcut");
            DesktopLayout snapshot = layout.snapshot();
            store.save(snapshot); DesktopLayout restored = store.load();
            check(restored.order().equals(layout.order()) && restored.dock().equals(layout.dock()), "Restart preserves layout");
            layout.drop("test.Activity0", false, false, 8);
            check(!snapshot.order().equals(layout.order()), "Save snapshot is independent of UI mutations");
            List<LauncherActivityInfo> refreshed = apps(13); refreshed.remove(3);
            restored.reconcile(refreshed);
            check(!restored.order().contains("test.Activity3") && !restored.dock().contains("test.Activity3")
                    && restored.order().get(restored.order().size() - 1).equals("test.Activity12"), "Removal compacts, installation appends");
            List<String> prior = new ArrayList<>(restored.order()); Collections.reverse(refreshed); restored.reconcile(refreshed);
            check(prior.equals(restored.order()), "Discovery order does not reset desktop");
            for (String id : new ArrayList<>(restored.dock())) restored.drop(id, true, false, restored.order().indexOf(id));
            store.save(restored); restored = store.load(); restored.reconcile(apps(14));
            check(restored.dock().isEmpty(), "Intentionally empty Dock survives refresh, restart and installation");
            byte[] saved = Files.readAllBytes(file);
            Path blocked = dir.resolve("blocked"); Files.write(blocked, new byte[]{1});
            try { new DesktopLayoutStore(blocked.resolve("layout")).save(restored); throw new AssertionError("Write failure ignored"); }
            catch (IOException expected) {}
            check(Arrays.equals(saved, Files.readAllBytes(file)), "Failed save leaves previous layout intact");
            for (String invalid : new String[]{"version=99\n", "version=1\napp.count=10001\ndock.count=0\n", "version=1\napp.count=2\napp.0=x\napp.1=x\ndock.count=0\n", "version=1\napp.count=0\ndock.count=7\n", "version=1\napp.count=1\ndock.count=0\n", "version=1\napp.count=-1\ndock.count=0\n"}) {
                Files.write(file, invalid.getBytes("UTF-8"));
                try { store.load(); throw new AssertionError("Corrupt layout accepted"); } catch (IOException expected) {}
                check(invalid.equals(new String(Files.readAllBytes(file), "UTF-8")), "Read failure must not overwrite file");
            }
            try (java.util.stream.Stream<Path> paths = Files.list(dir)) {
                check(paths.noneMatch(path -> path.toString().endsWith(".tmp")), "Temporary files cleaned up");
            }
            System.out.println("PASS: persistent order/Dock, empty Dock, installation/removal reconciliation, immutable saves, invalid data and save failures");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
}
