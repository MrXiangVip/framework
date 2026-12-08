package com.packages.launcher;

import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import com.android.widget.GridLayout;
import java.nio.file.*;
import java.util.*;
import java.io.File;
import javax.imageio.ImageIO;

public final class DesktopEditingTest {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static final class Harness {
        final LauncherSurface surface;
        final DesktopLayoutStore store;
        final DesktopLayout layout;
        final List<LauncherActivityInfo> apps = new ArrayList<>();
        DesktopPages pages;
        int launches, saves;
        String error;
        Harness(Path file) throws Exception {
            store = new DesktopLayoutStore(file); layout = store.load();
            String[] names = {"browser", "filebrowser", "video", "calendar", "clock", "camera", "gallery", "settings", "contact", "ebook", "messager", "mqchat"};
            String[] labels = {"浏览器", "文件", "视频", "日历", "时钟", "相机", "图库", "设置", "联系人", "阅读", "消息", "聊天"};
            for (int i = 0; i < names.length; i++) {
                String apk = "out/system/app/" + names[i] + "/" + names[i] + ".apk";
                apps.add(new LauncherActivityInfo("com.packages." + names[i], "test." + names[i], labels[i],
                        new File(apk).isFile() ? "res/drawable/icon.png" : "", apk));
            }
            layout.reconcile(apps);
            surface = new LauncherSurface(null, new LauncherSurface.Actions() {
                public void change(LauncherActivityInfo app, String action) {}
            });
            surface.setDropListener((id, fromDock, intoDock, index) -> {
                try {
                    if (layout.drop(id, fromDock, intoDock, index, surface.dockCapacity())) { build(); store.save(layout.snapshot()); saves++; }
                } catch (Exception failure) { error = failure.getMessage(); }
            });
            build(); measure(1280, 800);
        }
        void build() {
            int selected = surface.currentPage(); Map<String, LauncherActivityInfo> byId = new HashMap<>();
            for (LauncherActivityInfo app : apps) byId.put(app.activityName, app);
            List<GridLayout> grids = new ArrayList<>();
            for (int i = 0; i < layout.order().size(); i += 9) {
                GridLayout grid = new DesktopGrid(null);
                for (int j = i; j < Math.min(layout.order().size(), i + 9); j++) grid.addView(icon(byId.get(layout.order().get(j))), new ViewGroup.LayoutParams(-2, -2));
                grids.add(grid);
            }
            pages = new DesktopPages(null, grids); pages.jumpToPage(selected); surface.setDesktop(pages);
            List<AppIconView> icons = new ArrayList<>();
            for (String id : layout.dock()) icons.add(icon(byId.get(id)));
            surface.setDock(icons); surface.setAppCount(layout.order().size());
        }
        AppIconView icon(LauncherActivityInfo info) {
            AppIconView icon = new AppIconView(null, info); icon.setOnClickListener(view -> launches++);
            icon.onContextMenu(() -> surface.showApp(info, icon)); return icon;
        }
        void measure(int width, int height) { DesktopLayoutTest.layout(surface, width, height); }
        int[] slot(int slot) {
            int[] bounds = pages.dropBounds(pages.currentPage() * 9 + slot);
            return new int[]{pages.getLeft() + (bounds[0] + bounds[2]) / 2, pages.getTop() + (bounds[1] + bounds[3]) / 2};
        }
        int[] dock(int slot) {
            ViewGroup dock = surface.dockView(); int cell = (dock.getWidth() - 24) / surface.dockSlots();
            return new int[]{slot >= dock.getChildCount() && dock.getChildCount() > 0 ? dock.getRight() - 3
                    : dock.getLeft() + (dock.getWidth() - surface.dockSlots() * cell) / 2 + slot * cell + cell / 2, dock.getTop() + dock.getHeight() / 2};
        }
        void event(int action, int[] point) { surface.dispatchTouchEvent(new MotionEvent(action, point[0], point[1])); }
        void drag(int[] from, int[] to) { event(MotionEvent.ACTION_DOWN, from); event(MotionEvent.ACTION_MOVE, to); event(MotionEvent.ACTION_UP, to); measure(1280,800); }
        void image(String name) throws Exception {
            ImageIO.write(ViewRootImpl.renderToImage(surface, surface.getWidth(), surface.getHeight()), "png", new File("out/launcher-tests/" + name + ".png"));
        }
    }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("launcher-edit-test-");
        try {
            Path file = directory.resolve("layout.properties"); Harness h = new Harness(file);
            check(h.surface.findViewById("edit_desktop") == null, "No edit button");
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_UP, h.slot(0));
            check(h.launches == 1 && h.saves == 0, "Direct tap launches without saving");
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_UP, h.slot(4));
            check(h.launches == 1 && h.saves == 0, "Distant release without MOVE does not launch");
            String first = h.layout.order().get(0);
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_MOVE, h.slot(4));
            h.image("desktop-edit-drag"); check(h.saves == 0, "No persistence before release");
            h.event(MotionEvent.ACTION_UP, h.slot(4)); h.measure(1280,800);
            check(h.layout.order().get(4).equals(first) && h.saves == 1 && h.launches == 1, "Reorder inserts without launching");
            String pinned = h.layout.dock().get(0); h.drag(h.dock(0), h.slot(0));
            check(h.layout.dock().size() == 5 && !h.layout.dock().contains(pinned) && h.layout.order().get(0).equals(pinned), "Drag out of Dock unpins and repositions");
            h.drag(h.slot(0), h.dock(5));
            check(h.layout.dock().get(5).equals(pinned), "Drag into free Dock position pins");
            String dockFirst = h.layout.dock().get(0); h.drag(h.dock(0), h.dock(4));
            check(h.layout.dock().get(4).equals(dockFirst), "Reorder Dock");
            int saves = h.saves;
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_MOVE, h.slot(6));
            h.surface.dispatchKeyEvent(new KeyEvent(KeyEvent.DOWN, KeyEvent.ESCAPE, 0));
            h.event(MotionEvent.ACTION_UP, h.slot(6));
            check(h.saves == saves && h.launches == 1, "Escape cancels drag without committing");
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_MOVE, h.slot(6));
            h.event(MotionEvent.ACTION_CANCEL, h.slot(6)); h.event(MotionEvent.ACTION_UP, h.slot(6));
            check(h.saves == saves, "Focus-loss cancellation leaves layout unchanged");
            h.drag(h.slot(0), new int[]{20, 70}); check(h.saves == saves, "Outside drop cancels");
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_MOVE, h.slot(6));
            h.measure(640,800); h.event(MotionEvent.ACTION_UP, new int[]{200,300});
            check(h.saves == saves, "Resize cancels active drag"); h.measure(1280,800);
            String cross = h.layout.order().get(0);
            int[] edge = {h.pages.getRight() - 10, h.slot(0)[1]};
            h.event(MotionEvent.ACTION_DOWN, h.slot(0)); h.event(MotionEvent.ACTION_MOVE, edge);
            check(h.pages.currentPage() == 0, "Edge requires dwell");
            h.surface.advanceDrag(System.nanoTime() + 700000000L);
            check(h.pages.currentPage() == 1, "Edge dwell turns page");
            h.event(MotionEvent.ACTION_MOVE, h.slot(0)); h.event(MotionEvent.ACTION_UP, h.slot(0)); h.measure(1280,800);
            check(h.layout.order().get(9).equals(cross), "Cross-page drop retains source component"); h.image("desktop-edit-page-two");
            Harness restarted = new Harness(file);
            check(restarted.layout.order().equals(h.layout.order()) && restarted.layout.dock().equals(h.layout.dock()), "Restart restores reordered desktop and custom Dock");
            String notPinned = null; for (String id : h.layout.order()) if (!h.layout.dock().contains(id)) { notPinned = id; break; }
            h.pages.jumpToPage(h.layout.order().indexOf(notPinned) / 9);
            h.measure(640, 800);
            h.drag(h.slot(h.layout.order().indexOf(notPinned) % 9), h.dock(0));
            check(h.error != null && h.layout.dock().size() == 6, "Six slots fill a 640-pixel screen");
            h.error = null; h.measure(1280, 800);
            h.drag(h.slot(h.layout.order().indexOf(notPinned) % 9), h.dock(0));
            check(h.error == null && h.layout.dock().size() == 7, "Dock accepts more than six shortcuts");
            Harness expanded = new Harness(file);
            check(expanded.layout.dock().size() == 7, "Restart restores more than six shortcuts");
            h.measure(640, 800);
            check(h.layout.dock().size() == 7 && h.surface.dockCapacity() == 6, "Resize retains saved shortcuts");
            String extra = null;
            for (String id : h.layout.order()) if (!h.layout.dock().contains(id)) { extra = id; break; }
            h.pages.jumpToPage(h.layout.order().indexOf(extra) / 9);
            h.drag(h.slot(h.layout.order().indexOf(extra) % 9), h.dock(0));
            check(h.error != null && h.layout.dock().size() == 7, "Screen-width capacity rejects additional shortcut");
            for (int[] size : new int[][]{{640,800}, {800,480}}) {
                h.pages.jumpToPage(0); h.measure(size[0], size[1]);
                String moved = h.layout.order().get(0);
                h.drag(h.slot(0), h.slot(1));
                check(h.layout.order().get(1).equals(moved), "Narrow/short screen drag uses local coordinates");
            }
            while (!h.layout.dock().isEmpty()) h.drag(h.dock(0), h.slot(0));
            check(h.surface.dockView().getWidth() == 112 && h.layout.dock().isEmpty(), "Empty Dock has a compact drag target");
            h.image("desktop-edit-empty-dock");
            String newPin = h.layout.order().get(h.pages.currentPage() * 9);
            h.drag(h.slot(0), h.dock(0));
            check(h.layout.dock().equals(Collections.singletonList(newPin)), "Pin into intentionally empty Dock");
            h.measure(1280,800); int before = h.launches;
            DesktopLayoutTest.click(h.surface, h.surface.dockView().getChildAt(0), 1);
            check(h.launches == before + 1, "Dock tap launches after dragging");
            System.out.println("PASS: direct drag reorder, Dock pin/unpin/reorder/full, edge dwell, no accidental launches, cancellation/resize and restart");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
}
