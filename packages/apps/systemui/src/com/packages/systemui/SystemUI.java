package com.packages.systemui;

import com.android.app.Activity;
import com.android.am.ActivityManagerClient;
import com.android.os.Handler;
import com.android.view.WindowManager;
import com.android.view.ViewGroup;
import com.android.wm.XWindow;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Independent system process; panel is a second window, never part of Launcher. */
public class SystemUI extends Activity {
    public static final int BAR_HEIGHT = 32;
    private SystemUIView bar, panel;
    private boolean closed;
    private final ExecutorService actions = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "systemui-actions"); t.setDaemon(true); return t;
    });
    private final Handler tick = new Handler(message -> {
        if (!closed && bar != null) {
            bar.invalidate();
            if (panel != null) panel.invalidate();
            scheduleTick();
        }
        return true;
    });
    private void scheduleTick() { tick.sendMessageDelayed(tick.obtainMessage(0, null), 1000); }
    @Override protected void onCreate() {
        super.onCreate();
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BAR_HEIGHT);
        attrs.systemUi = 1; attrs.setTitle("Framework SystemUI");
        getWindow().setAttributes(attrs);
        bar = new SystemUIView(this, false, this::togglePanel, this::openSettings);
        setContentView(bar);
        scheduleTick();
    }
    void togglePanel() {
        if (panel != null) { dismissPanel(); return; }
        int[] display = XWindow.getDisplaySize();
        panel = new SystemUIView(this, true, this::dismissPanel, this::openSettings);
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(Math.min(420, display[0]), Math.min(360, display[1]-BAR_HEIGHT));
        attrs.systemUi = 2; attrs.setTitle("Framework Quick Panel");
        try { new com.android.view.WindowManagerImpl(this).addView(panel, attrs); }
        catch (RuntimeException failure) { panel = null; throw failure; }
    }
    void dismissPanel() {
        if (panel != null) { getWindowManager().removeView(panel); panel = null; }
    }
    private void openSettings() {
        dismissPanel();
        actions.execute(() -> {
            try { ActivityManagerClient.startActivity("com.packages.settings.MainActivity"); }
            catch (Exception e) { com.android.util.Log.w("SystemUI settings: " + e.getMessage()); }
        });
    }
    @Override protected void onDestroy() {
        closed = true; tick.removeMessages(0); dismissPanel(); actions.shutdownNow(); super.onDestroy();
    }
}
