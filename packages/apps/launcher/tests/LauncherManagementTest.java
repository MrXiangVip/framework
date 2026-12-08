package com.packages.launcher;

import com.android.os.*;
import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import com.android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

public final class LauncherManagementTest {
    static LauncherSurface surface;
    static AppIconView icon;
    static List<String> actions = new ArrayList<>();
    static LauncherActivityInfo user = new LauncherActivityInfo("test.user", "test.User", "示例用户应用", "", "unused", false, false);
    static LauncherActivityInfo system = new LauncherActivityInfo("test.system", "test.System", "日历", "", "unused", true, false);
    static LauncherActivityInfo protectedApp = new LauncherActivityInfo("test.home", "test.Home", "桌面", "", "unused", true, true);
    static int clicks;
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void layout() {
        surface.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        surface.layout(0, 0, 640, 800);
    }
    static void setup() {
        surface = new LauncherSurface(null, new LauncherSurface.Actions() {
            public void disabled() { surface.showDisabled(Collections.singletonList(system)); }
            public void change(LauncherActivityInfo app, String action) { actions.add(action + ":" + app.packageName); surface.closeMenu(); }
        }, () -> {});
        GridLayout grid = new GridLayout(null);
        icon = new AppIconView(null, user); icon.setOnClickListener(v -> clicks++); icon.onContextMenu(() -> surface.showApp(user, icon));
        grid.addView(icon, new ViewGroup.LayoutParams(156, 180));
        surface.setDesktop(new DesktopPages(null, Collections.singletonList(grid))); layout();
    }
    static int[] center(View view) {
        int x = view.getWidth() / 2, y = view.getHeight() / 2;
        for (View v = view; v != surface; v = (View) v.getParent()) { x += v.getLeft(); y += v.getTop(); }
        return new int[]{x, y};
    }
    static void click(View view, int button) {
        int[] p = center(view);
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN, p[0], p[1], button, 0, 0));
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_UP, p[0], p[1], button, 0, 0)); layout();
    }
    static View find(String id) { return surface.findViewById(id); }
    static void image(String name) throws Exception {
        ImageIO.write(ViewRootImpl.renderToImage(surface, 640, 800), "png", new File("out/launcher-tests/" + name + ".png"));
    }
    static void headless() throws Exception {
        click(icon, 1); check(clicks == 1, "Left click still launches");
        click(icon, 3); check(clicks == 1 && find("application_menu") != null, "Right click opens menu without launch"); image("app-menu");
        check(find("app_action").getWidth() < 300 && Math.abs(center(find("app_action"))[1] - center(icon)[1]) < 240,
                "Context action is compact and anchored near the icon");
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN, 620, 700));
        surface.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_UP, 620, 700));
        check(find("application_menu") == null && clicks == 1, "Outside click dismisses without launching desktop apps");
        icon.layout(480, 430, 636, 610);
        int anchorCenterY = center(icon)[1];
        surface.showApp(user, icon); layout();
        int[] edge = center(find("app_action"));
        check(edge[0] < 640 && edge[1] < 800 && edge[1] < anchorCenterY,
                "Popup flips above an icon at the bottom edge and stays inside the window");
        surface.closeMenu(); click(icon, 3);
        click(find("app_action"), 1); check(actions.isEmpty(), "First action only asks for confirmation"); image("delete-confirmation");
        click(find("app_cancel"), 1); check(actions.isEmpty(), "Cancel is non-destructive");
        click(find("app_action"), 1); click(find("app_action"), 1);
        check(actions.equals(Collections.singletonList("delete:test.user")), "Confirmed user deletion");
        surface.showApp(system); layout(); click(find("app_action"), 1); image("disable-confirmation"); click(find("app_action"), 1);
        check(actions.get(1).equals("disable:test.system"), "System action disables instead of deleting");
        surface.showApp(protectedApp); layout();
        check(find("app_action").getWidth() == 0, "Protected component has no destructive action"); image("protected-app");
        surface.dispatchKeyEvent(new KeyEvent(KeyEvent.DOWN, KeyEvent.ESCAPE, 0)); check(find("application_menu") == null, "Escape closes menu");
        click(find("disabled_apps"), 1); image("disabled-apps");
        click(find("disabled_row_0"), 1); check(actions.get(2).equals("enable:test.system"), "Recovery entry re-enables application");
        List<LauncherActivityInfo> many = Arrays.asList(system, system, system, system, system, system);
        surface.showDisabled(many);
        surface.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        surface.layout(0, 0, 400, 400);
        check(find("app_cancel").getBottom() <= 400 && find("disabled_next").getBottom() <= 400, "Compact window keeps recovery navigation accessible");
        surface.closeMenu(); layout();
        surface.busy = true; click(icon, 3); check(find("application_menu") == null, "Busy management blocks new input"); surface.busy = false;
        System.out.println("PASS: right-click menu, confirmation/cancel, delete versus disable, protected components, enable recovery and modal busy input");
    }
    static ViewRootImpl window;
    static int stage;
    static long deadline;
    static String driver;
    static void nativeClick(View view, int button) throws Exception {
        int[] p = center(view);
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        int code = new ProcessBuilder(driver, pid, Integer.toString(button), "" + p[0], "" + p[1], "0").inheritIO().start().waitFor();
        check(code == 0, "Native event driver");
    }
    static void tick() throws Exception {
        if (System.nanoTime() > deadline) throw new AssertionError("Native menu timeout at stage " + stage);
        if (stage == 0) { nativeClick(icon, 3); stage++; }
        else if (stage == 1 && find("application_menu") != null) { image("native-right-menu"); nativeClick(find("app_action"), 1); stage++; }
        else if (stage == 2 && ((Button) find("app_action")).getText().startsWith("确认")) { image("native-confirmation"); nativeClick(find("app_action"), 1); stage++; }
        else if (stage == 3 && actions.contains("delete:test.user")) { nativeClick(find("disabled_apps"), 1); stage++; }
        else if (stage == 4 && find("disabled_row_0") != null) { nativeClick(find("disabled_row_0"), 1); stage++; }
        else if (stage == 5 && actions.contains("enable:test.system")) {
            System.out.println("PASS: native X11 right click, confirmation and disabled-application restore routing"); window.close(); System.exit(0);
        }
    }
    public static void main(String[] args) throws Exception {
        new File("out/launcher-tests").mkdirs();
        if (args.length == 0) { setup(); headless(); return; }
        Looper.prepareMainLooper(); setup(); driver = args[0];
        window = new ViewRootImpl(null, 0);
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(640, 800); attrs.setTitle("Launcher management test");
        window.setView(surface, attrs, null, 0); deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        Handler handler = new Handler(message -> {
            try { tick(); } catch (Throwable e) { e.printStackTrace(); window.close(); System.exit(1); } return true;
        });
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(() -> handler.sendMessage(handler.obtainMessage(0, null)), 100, 100, TimeUnit.MILLISECONDS);
        Looper.loop();
    }
}
