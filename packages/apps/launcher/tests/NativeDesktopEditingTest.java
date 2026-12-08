package com.packages.launcher;

import com.android.os.*;
import com.android.view.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Real JNI event polling and UI traversals; native driver targets this process only. */
public final class NativeDesktopEditingTest {
    static DesktopEditingTest.Harness h;
    static ViewRootImpl root;
    static String driver, dragged;
    static int stage;
    static long deadline;
    static Path directory;
    static void check(boolean value, String message) { DesktopEditingTest.check(value, message); }
    static void send(String kind, int[] point) throws Exception {
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        check(new ProcessBuilder(driver, pid, kind, "" + point[0], "" + point[1]).inheritIO().start().waitFor() == 0, "Native driver");
    }
    static void cleanup() throws Exception {
        if (root != null) root.close();
        try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
        }
    }
    static void tick() throws Exception {
        check(System.nanoTime() < deadline, "Native edit timeout at stage " + stage);
        check(h.error == null, "Native drop failed: " + h.error);
        switch (stage) {
            case 0: send("down", h.slot(0)); break;
            case 1: send("up", h.slot(0)); break;
            case 2: check(h.launches == 1, "Native direct tap"); dragged = h.layout.order().get(0); send("down", h.slot(0)); break;
            case 3: send("move", h.slot(4)); break;
            case 4: check(h.saves == 0, "Native MOVE must not save"); h.image("native-desktop-edit-drag"); send("up", h.slot(4)); break;
            case 5: check(h.layout.order().get(4).equals(dragged) && h.saves == 1 && h.launches == 1, "Native reorder"); send("down", h.dock(0)); break;
            case 6: send("move", h.slot(0)); break;
            case 7: send("up", h.slot(0)); break;
            case 8: check(h.layout.dock().size() == 5 && h.saves == 2, "Native unpin"); send("down", h.slot(0)); break;
            case 9: send("move", h.dock(5)); break;
            case 10: send("up", h.dock(5)); break;
            case 11: check(h.layout.dock().size() == 6 && h.layout.dock().get(5).equals(dragged) && h.saves == 3, "Native pin"); send("down", h.slot(0)); break;
            case 12: send("move", new int[]{h.pages.getRight() - 10, h.slot(0)[1]}); break;
            case 13: if (h.pages.currentPage() != 1) return; send("move", h.slot(0)); break;
            case 14: send("up", h.slot(0)); break;
            case 15:
                check(h.layout.order().get(9).equals(dragged) && h.saves == 4 && h.launches == 1, "Native edge turn and cross-page drop");
                DesktopLayout restored = h.store.load();
                check(restored.order().equals(h.layout.order()) && restored.dock().equals(h.layout.dock()), "Native persisted state");
                h.image("native-desktop-edit-saved"); send("escape", new int[]{0,0}); break;
            case 16: send("down", h.slot(0)); break;
            case 17: send("up", h.slot(0)); break;
            case 18:
                check(h.launches == 2, "Native tap after drag launches once");
                System.out.println("PASS: native X11 direct tap, direct drag reorder, Dock pin/unpin, edge dwell/cross-page drop, persistence and normal tap");
                cleanup(); System.exit(0); break;
        }
        stage++;
    }
    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper(); driver = args[0];
        directory = Files.createTempDirectory("launcher-native-edit-");
        h = new DesktopEditingTest.Harness(directory.resolve("layout.properties"));
        root = new ViewRootImpl(null, 0);
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(1280, 800);
        attrs.desktop = true; attrs.setTitle("Launcher native editing test"); root.setView(h.surface, attrs, null, 0);
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        Handler handler = new Handler(message -> {
            try { tick(); } catch (Throwable error) {
                error.printStackTrace(); try { cleanup(); } catch (Exception ignored) {} System.exit(1);
            }
            return true;
        });
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread thread = new Thread(r); thread.setDaemon(true); return thread; });
        timer.scheduleWithFixedDelay(() -> handler.sendMessage(handler.obtainMessage(0, null)), 300, 100, TimeUnit.MILLISECONDS);
        Looper.loop();
    }
}
