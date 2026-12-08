package com.packages.launcher;

import com.android.am.ActivityManagerClient;
import com.android.app.Activity;
import com.android.os.Handler;
import com.android.pm.LauncherActivityInfo;
import com.android.util.Log;
import com.android.view.ViewGroup;
import com.android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public class Launcher extends Activity {
    private LauncherSurface surface;
    private Handler ui;
    private boolean destroyed;
    private DesktopLayout layout;
    private boolean layoutRead;
    private boolean layoutWritable = true;
    private DesktopLayoutStore layoutStore;
    private List<LauncherActivityInfo> appEntries = Collections.emptyList();
    // Short file writes run separately from potentially stalled AMS requests.
    private final ExecutorService layoutIO = Executors.newSingleThreadExecutor(r -> new Thread(r, "launcher-layout"));
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "launcher-management"); worker.setDaemon(true); return worker;
    });

    @Override protected void onCreate() {
        super.onCreate();
        getWindow().setDesktop(true);
        ui = new Handler(message -> { if (!destroyed) ((Runnable) message.obj).run(); return true; });
        surface = new LauncherSurface(this, new LauncherSurface.Actions() {
            public void disabled() { refresh(true, null, null); }
            public void change(LauncherActivityInfo app, String action) { changeApp(app, action); }
        }, () -> refresh(false, null, null));
        layoutStore = DesktopLayoutStore.userStore();
        surface.setDropListener((id, fromDock, intoDock, index) -> {
            if (layout == null || surface.busy || destroyed) return;
            try {
                if (layout.drop(id, fromDock, intoDock, index, surface.dockCapacity())) {
                    buildDesktop(appEntries); layoutWritable = true; saveLayout();
                }
            } catch (IllegalStateException error) { toast(error.getMessage()); }
        });
        setContentView(surface);
        refresh(false, null, null);
        tickClock();
    }

    private void changeApp(LauncherActivityInfo app, String action) {
        if (app.protectedApp) { toast("受保护的系统组件，不能修改"); return; }
        refresh(action.equals("enable"), () -> {
            if (action.equals("delete")) ActivityManagerClient.removeApplication(app.packageName);
            else if (action.equals("disable")) ActivityManagerClient.disableApplication(app.packageName);
            else ActivityManagerClient.enableApplication(app.packageName);
        }, action.equals("delete") ? "已删除应用，应用数据保留" : action.equals("disable") ? "已停用，可在“已停用应用”中恢复" : "已重新启用");
    }

    private void refresh(boolean disabledPage, Runnable operation, String success) {
        if (surface.busy || destroyed) return;
        surface.cancelDrag(); surface.busy = true; surface.invalidate();
        io.execute(() -> {
            List<LauncherActivityInfo> apps = null, disabled = null;
            String error = null;
            boolean changed = false;
            DesktopLayout restored = null;
            String layoutWarning = null;
            if (!layoutRead) {
                try { restored = layoutStore.load(); }
                catch (java.io.IOException errorReading) { layoutWarning = "布局读取失败，暂用默认布局：" + errorReading.getMessage(); }
                layoutRead = true;
            }
            try {
                if (operation != null) { operation.run(); changed = true; }
                apps = ActivityManagerClient.getLauncherActivities();
                if (disabledPage) disabled = ActivityManagerClient.getDisabledApplications();
            } catch (Exception e) {
                error = (changed ? "操作已完成，但列表刷新失败：" : "操作未确认成功，请刷新检查：") + e.getMessage();
                Log.w(error);
            }
            final List<LauncherActivityInfo> entries = apps, hidden = disabled;
            final String failure = error, warning = layoutWarning;
            final DesktopLayout initialLayout = restored;
            ui.sendMessage(ui.obtainMessage(1, (Runnable) () -> {
                surface.busy = false;
                if (layout == null) layout = initialLayout == null ? new DesktopLayout() : initialLayout;
                if (warning != null) layoutWritable = false;
                if (entries != null) {
                    buildDesktop(entries);
                    if (layoutWritable) saveLayout();
                }
                if (warning != null) toast(warning);
                if (failure != null) { surface.closeMenu(); toast(failure); }
                else {
                    if (disabledPage) surface.showDisabled(hidden); else surface.closeMenu();
                    if (success != null) toast(success);
                }
                surface.requestLayout(); surface.invalidate();
            }));
        });
    }

    private void buildDesktop(List<LauncherActivityInfo> apps) {
        int selectedPage = surface.currentPage();
        appEntries = new ArrayList<>(apps);
        layout.reconcile(apps);
        Map<String, LauncherActivityInfo> byId = new HashMap<>();
        for (LauncherActivityInfo app : apps) byId.put(app.activityName, app);
        List<GridLayout> grids = new ArrayList<>();
        List<String> order = layout.order();
        int count = Math.max(1, (order.size() + DesktopLayout.PAGE_SIZE - 1) / DesktopLayout.PAGE_SIZE);
        for (int page = 0; page < count; page++) {
            GridLayout grid = new DesktopGrid(this);
            for (int i = page * DesktopLayout.PAGE_SIZE; i < Math.min(order.size(), (page + 1) * DesktopLayout.PAGE_SIZE); i++)
                grid.addView(createIcon(byId.get(order.get(i))), new ViewGroup.LayoutParams(-2, -2));
            if (apps.isEmpty()) {
                TextView empty = new TextView(this); empty.setText("没有可用应用");
                grid.addView(empty, new ViewGroup.LayoutParams(-2, -2));
            }
            grids.add(grid);
        }
        DesktopPages pages = new DesktopPages(this, grids);
        pages.jumpToPage(selectedPage);
        surface.setDesktop(pages);
        List<AppIconView> shortcuts = new ArrayList<>();
        for (String id : layout.dock()) shortcuts.add(createIcon(byId.get(id)));
        surface.setDock(shortcuts);
        surface.setAppCount(order.size());
    }

    private void saveLayout() {
        DesktopLayout snapshot = layout.snapshot();
        layoutIO.execute(() -> {
            try { layoutStore.save(snapshot); }
            catch (java.io.IOException error) {
                Log.w("Desktop layout not saved: " + error.getMessage());
                ui.sendMessage(ui.obtainMessage(1, (Runnable) () -> toast("布局保存失败，本次调整仅在当前会话有效：" + error.getMessage())));
            }
        });
    }

    private AppIconView createIcon(LauncherActivityInfo info) {
        AppIconView icon = new AppIconView(this, info);
        icon.onContextMenu(() -> surface.showApp(info, icon));
        icon.setOnClickListener(view -> {
            if (surface.busy || destroyed) return;
            io.execute(() -> {
                try { ActivityManagerClient.startActivity(info.activityName); }
                catch (RuntimeException error) {
                    ui.sendMessage(ui.obtainMessage(1, (Runnable) () -> toast("启动失败：" + error.getMessage())));
                }
            });
        });
        return icon;
    }

    private void tickClock() {
        if (destroyed) return;
        surface.invalidate();
        ui.sendMessageDelayed(ui.obtainMessage(2, (Runnable) this::tickClock),
                60000 - System.currentTimeMillis() % 60000);
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    @Override protected void onDestroy() {
        destroyed = true;
        if (surface != null) surface.cancelDrag();
        io.shutdownNow();
        layoutIO.shutdown(); // Drain already queued immutable snapshots on normal destruction.
        if (ui != null) { ui.removeMessages(1); ui.removeMessages(2); }
        super.onDestroy();
    }
}
