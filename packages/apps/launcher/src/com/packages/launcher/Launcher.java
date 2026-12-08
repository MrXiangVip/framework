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
        surface.busy = true; surface.invalidate();
        io.execute(() -> {
            List<LauncherActivityInfo> apps = null, disabled = null;
            String error = null;
            boolean changed = false;
            try {
                if (operation != null) { operation.run(); changed = true; }
                apps = ActivityManagerClient.getLauncherActivities();
                if (disabledPage) disabled = ActivityManagerClient.getDisabledApplications();
            } catch (Exception e) {
                error = (changed ? "操作已完成，但列表刷新失败：" : "操作未确认成功，请刷新检查：") + e.getMessage();
                Log.w(error);
            }
            final List<LauncherActivityInfo> entries = apps, hidden = disabled;
            final String failure = error;
            ui.sendMessage(ui.obtainMessage(1, (Runnable) () -> {
                surface.busy = false;
                if (entries != null) buildDesktop(entries);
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
        List<GridLayout> grids = new ArrayList<>();
        int count = Math.max(1, (apps.size() + 8) / 9);
        for (int page = 0; page < count; page++) {
            GridLayout grid = new DesktopGrid(this);
            for (int i = page * 9; i < Math.min(apps.size(), (page + 1) * 9); i++) {
                final LauncherActivityInfo info = apps.get(i);
                AppIconView icon = createIcon(info);
                grid.addView(icon, new ViewGroup.LayoutParams(-2, -2));
            }
            if (apps.isEmpty()) {
                TextView empty = new TextView(this); empty.setText("没有可用应用");
                grid.addView(empty, new ViewGroup.LayoutParams(-2, -2));
            }
            grids.add(grid);
        }
        surface.setDesktop(new DesktopPages(this, grids));
        List<AppIconView> shortcuts = new ArrayList<>();
        Set<String> pinned = new HashSet<>();
        for (String category : new String[]{"browser", "filebrowser", "video", "calendar", "clock", "camera"}) {
            for (LauncherActivityInfo app : apps) {
                if (app.packageName.toLowerCase(Locale.ROOT).contains(category) && pinned.add(app.activityName)) {
                    shortcuts.add(createIcon(app)); break;
                }
            }
        }
        for (LauncherActivityInfo app : apps) {
            if (shortcuts.size() >= 6) break;
            if (pinned.add(app.activityName)) shortcuts.add(createIcon(app));
        }
        surface.setDock(shortcuts);
        surface.setAppCount(apps.size());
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
        io.shutdownNow();
        if (ui != null) { ui.removeMessages(1); ui.removeMessages(2); }
        super.onDestroy();
    }
}
