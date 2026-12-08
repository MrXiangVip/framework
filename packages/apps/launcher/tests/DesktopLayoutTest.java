package com.packages.launcher;

import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import com.android.widget.GridLayout;
import java.util.*;
import java.io.File;
import javax.imageio.ImageIO;

public final class DesktopLayoutTest {
    static int launches;
    static DesktopPages pages;
    static LauncherSurface createSurface() {
        LauncherSurface surface = new LauncherSurface(null, new LauncherSurface.Actions() {
            public void change(LauncherActivityInfo app, String action) {}
        });
        List<GridLayout> grids = new ArrayList<>();
        List<AppIconView> dock = new ArrayList<>();
        String[] packages = {"browser", "filebrowser", "video", "calendar", "clock", "camera", "gallery", "settings", "contact", "ebook", "messager", "mqchat"};
        String[] labels = {"浏览器", "文件", "视频", "日历", "时钟", "相机", "图库", "设置", "联系人", "阅读", "消息", "聊天"};
        for (int p = 0; p < 2; p++) {
            GridLayout grid = new DesktopGrid(null);
            for (int i = p * 9; i < Math.min(packages.length, (p + 1) * 9); i++) {
                String apk = "out/system/app/" + packages[i] + "/" + packages[i] + ".apk";
                LauncherActivityInfo info = new LauncherActivityInfo("com.packages." + packages[i], "test." + packages[i], labels[i],
                        new File(apk).isFile() ? "res/drawable/icon.png" : "", apk, true, false);
                AppIconView icon = icon(surface, info);
                grid.addView(icon, new ViewGroup.LayoutParams(-2, -2));
                if (i < 6) dock.add(icon(surface, info));
            }
            grids.add(grid);
        }
        pages = new DesktopPages(null, grids);
        surface.setDesktop(pages); surface.setDock(dock); surface.setAppCount(packages.length);
        return surface;
    }
    static AppIconView icon(LauncherSurface surface, LauncherActivityInfo info) {
        AppIconView icon = new AppIconView(null, info);
        icon.setOnClickListener(view -> launches++);
        icon.onContextMenu(() -> surface.showApp(info, icon));
        return icon;
    }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void layout(LauncherSurface surface, int width, int height) {
        surface.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        surface.layout(0, 0, width, height);
    }
    static void click(LauncherSurface surface, View target, int button) {
        int x = target.getWidth() / 2, y = target.getHeight() / 2;
        for (View view = target; view != surface; view = (View) view.getParent()) { x += view.getLeft(); y += view.getTop(); }
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN, x, y, button, 0, 0));
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_UP, x, y, button, 0, 0));
    }
    public static void main(String[] args) throws Exception {
        new File("out/launcher-tests").mkdirs();
        LauncherSurface surface = createSurface();
        for (int[] size : new int[][]{{1280,800}, {1920,1080}, {640,800}, {800,480}}) {
            layout(surface, size[0], size[1]);
            ViewGroup dock = (ViewGroup) surface.findViewById("desktop_dock");
            check(pages.getBottom() <= dock.getTop(), "Pages overlap Dock");
            check(dock.getLeft() >= 0 && dock.getRight() <= size[0], "Dock outside display");
            check(pages.getLeft() >= 0 && pages.getRight() <= size[0], "Pages outside display");
            check(Math.abs(dock.getLeft() * 2 + dock.getWidth() - size[0]) <= 1, "Dock centered on screen");
            check(Math.abs(pages.getLeft() * 2 + pages.indicator.getLeft() * 2 + pages.indicator.getWidth() - size[0]) <= 1, "Page indicator centered on screen");
            check(dock.getWidth() == Math.min(size[0] - 32, dock.getChildCount() * 88 + 24), "Dock has no reserved slots");
            int first = dock.getChildAt(0).getLeft(), last = dock.getChildAt(dock.getChildCount() - 1).getRight();
            check(Math.abs(first - (dock.getWidth() - last)) <= 1, "Dock icons centered within bar");
            int before = launches;
            click(surface, dock.getChildAt(0), 1);
            check(launches == before + 1, "Dock launches once at " + Arrays.toString(size));
            click(surface, dock.getChildAt(0), 3);
            layout(surface, size[0], size[1]);
            check(surface.findViewById("application_menu") != null && launches == before + 1, "Dock right click opens management without launching");
            surface.dispatchKeyEvent(new KeyEvent(KeyEvent.DOWN, KeyEvent.ESCAPE, 0));
            check(surface.findViewById("application_menu") == null, "Escape closes menu");
            ImageIO.write(ViewRootImpl.renderToImage(surface, size[0], size[1]), "png", new File("out/launcher-tests/desktop-" + size[0] + "x" + size[1] + ".png"));
        }
        check(surface.findViewById("refresh_apps") == null && surface.findViewById("disabled_apps") == null, "No desktop management buttons");
        surface.dispatchKeyEvent(new KeyEvent(KeyEvent.DOWN, KeyEvent.RIGHT, 0));
        pages.advanceAnimation(System.nanoTime() + 1000000000L);
        check(pages.currentPage() == 1, "Keyboard moves to next page");
        surface.dispatchKeyEvent(new KeyEvent(KeyEvent.DOWN, KeyEvent.LEFT, 0));
        pages.advanceAnimation(System.nanoTime() + 1000000000L);
        check(pages.currentPage() == 0, "Keyboard returns to previous page");
        surface.setDock(Collections.emptyList()); layout(surface, 640, 800);
        check(((ViewGroup) surface.findViewById("desktop_dock")).getChildCount() == 0, "Refreshing removes stale Dock entries");
        System.out.println("PASS: responsive desktop, Dock launch/context menu, no desktop header buttons, keyboard paging and entry updates");
    }
}
