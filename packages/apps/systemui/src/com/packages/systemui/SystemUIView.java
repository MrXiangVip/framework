package com.packages.systemui;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.view.View;
import com.android.view.MotionEvent;
import com.android.view.KeyEvent;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Only local clock/date and working actions; no simulated hardware status. */
final class SystemUIView extends View {
    private final boolean panel;
    private final Runnable toggle, settings;
    private int downY;
    private boolean pressed;
    SystemUIView(Context context, boolean panel, Runnable toggle, Runnable settings) {
        super(context, null); this.panel = panel; this.toggle = toggle; this.settings = settings;
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(panel ? 420 : 1280, w), resolveSize(panel ? 360 : SystemUI.BAR_HEIGHT, h));
    }
    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        LocalDateTime now = LocalDateTime.now();
        if (!panel) {
            c.drawColor(0xff172131);
            c.drawText(now.format(DateTimeFormatter.ofPattern("HH:mm")), 18, 22, 15, 0xfff4f7fc);
            if (w > 520) c.drawText(now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.SIMPLIFIED_CHINESE)), 82, 22, 13, 0xffbdc9db);
            String label = w > 260 ? "系统面板  ﹀" : "﹀";
            c.drawText(label, Math.max(4, w-112), 22, 13, 0xffdbe6f8);
            c.fillRect(0, h-1, w, 1, 0xff324057);
            return;
        }
        c.drawColor(0xffeef2f8);
        c.drawText(now.format(DateTimeFormatter.ofPattern("HH:mm")), 24, 58, 34, 0xff203149);
        c.drawText("收起  ∧", Math.max(180,w-90), 32, 13, 0xff536b8c);
        c.drawText(now.format(DateTimeFormatter.ofPattern("yyyy年M月d日  EEEE", java.util.Locale.SIMPLIFIED_CHINESE)), 24, 88, 14, 0xff667892);
        c.fillRect(20, 110, Math.max(0,w-40), 60, 0xffdbe7fb);
        c.drawText("系统设置", 36, 137, 17, 0xff254a80);
        c.drawText("壁纸 · 应用管理 · 设备信息", 36, 157, 12, 0xff526c92);
        if (h > 230) {
            c.drawText("通知", 24, 211, 16, 0xff243851);
            c.drawText("暂无通知", 24, 249, 14, 0xff79879b);
        }
        c.fillRect(Math.max(0,w/2-22), Math.max(0,h-14), 44, 3, 0xffaab7ca);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) { pressed = true; downY = event.getY(); return true; }
        if (event.getAction() == MotionEvent.ACTION_CANCEL) { pressed = false; return true; }
        if (event.getAction() == MotionEvent.ACTION_UP) {
            if (!pressed) return true;
            pressed = false;
            if (panel && downY >= 110 && downY < 170 && event.getY() >= 110 && event.getY() < 170) settings.run();
            else if (!panel || event.getY() < 44 || event.getY()-downY < -30 || event.getY() > getHeight()-30) toggle.run();
            return true;
        }
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (panel && event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) { toggle.run(); return true; }
        return super.dispatchKeyEvent(event);
    }
}
