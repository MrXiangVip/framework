package com.packages.launcher;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import com.android.widget.*;
import java.util.*;

/** Desktop and a modal application menu; all coordinates stay in this window. */
final class LauncherSurface extends ViewGroup {
    interface Actions {
        void change(LauncherActivityInfo app, String action);
    }
    private View desktop;
    private final DesktopDrag drag;
    interface DropListener { void drop(String id, boolean fromDock, boolean intoDock, int index); }
    private DropListener dropListener;
    void setDropListener(DropListener listener) { dropListener = listener; }
    void commitDrop(String id, boolean fromDock, boolean intoDock, int index) {
        if (dropListener != null) dropListener.drop(id, fromDock, intoDock, index);
    }
    DesktopPages desktopPages() { return desktop instanceof DesktopPages ? (DesktopPages) desktop : null; }
    ViewGroup dockView() { return dock; }
    // Keep existing shortcuts visible on a narrower screen; do not discard saved pins.
    int dockCapacity() { return Math.max(1, (getMeasuredWidth() - 56) / 88); }
    int dockSlots() { return Math.max(1, dock.getChildCount()); }
    int currentPage() { return desktopPages() == null ? 0 : desktopPages().currentPage(); }
    void cancelDrag() { drag.cancel(); }
    boolean interacting() { return drag.captured() || menu.getParent() != null; }
    void advanceDrag(long now) { drag.advance(now); }
    private final Menu menu;
    private final Dock dock;
    private java.awt.image.BufferedImage chrome, wallpaper, fallback;
    void setWallpaper(java.awt.image.BufferedImage image) {
        wallpaper = image; fallback = null;
        if (desktopPages() != null) desktopPages().setWallpaperContrast(true);
        invalidate();
    }
    private int appCount;
    private boolean wide() { return getMeasuredWidth() >= 1000 && getMeasuredHeight() >= 650; }
    private int desktopTop() { return getMeasuredHeight() < 600 ? 86 : 112; }
    private int desktopLeft() { return wide() ? 360 : 20; }
    void setAppCount(int count) { appCount = count; invalidate(); }
    void setDock(List<AppIconView> icons) {
        drag.cancel();
        while (dock.getChildCount() > 0) dock.removeView(dock.getChildAt(0));
        for (AppIconView icon : icons) { icon.setDockStyle(); dock.addView(icon, new LayoutParams(-2, -2)); }
        chrome = null; requestLayout(); invalidate();
    }
    boolean busy;

    LauncherSurface(Context context, Actions actions) {
        super(context);
        menu = new Menu(context, actions);
        dock = new Dock(context);
        drag = new DesktopDrag(this);
        addView(dock, new LayoutParams(-2, -2));
        TextView loading = new TextView(context); loading.setText("正在读取应用…"); setDesktop(loading);
    }

    private Button button(Context context, String id, String text, Runnable action) {
        Button button = new Button(context) {
            { mBackground = null; }
            @Override protected void onDraw(Canvas canvas) {
                canvas.fillRect(0, 0, getWidth(), getHeight(), isPressed() ? 0x55ffffff : 0x22ffffff);
                canvas.drawText(getText(), 12, (getHeight() + getTextSize()) / 2 - 3, getTextSize(), DesktopTheme.INK);
            }
        }; button.setId(id); button.setText(text);
        button.setTextSize(17);
        button.setOnClickListener(v -> { if (!busy) action.run(); }); return button;
    }

    void setDesktop(View view) {
        drag.cancel();
        if (desktop != null) removeView(desktop);
        desktop = view; addView(view, 0, new LayoutParams(-1, -1));
        if (desktopPages() != null) desktopPages().setWallpaperContrast(wallpaper != null);
    }

    void showApp(LauncherActivityInfo app) { showApp(app, null); }

    void showApp(LauncherActivityInfo app, View anchor) {
        if (busy) return;
        menu.anchorX = getWidth() / 2; menu.anchorY = getHeight() / 2; menu.anchorHeight = 0;
        if (anchor != null) {
            menu.anchorX = 0; menu.anchorY = 0; menu.anchorHeight = anchor.getHeight();
            for (View v = anchor; v != this && v != null; v = (View) v.getParent()) {
                menu.anchorX += v.getLeft(); menu.anchorY += v.getTop();
            }
            // Grid cells can stretch vertically; the painted icon stays centered.
            if (anchor instanceof AppIconView) {
                AppIconView icon = (AppIconView) anchor;
                menu.anchorY += icon.iconTop();
                menu.anchorHeight = icon.iconSize() + 26;
            }
        }
        menu.selected = app; menu.mode = 1; showMenu();
    }

    void closeMenu() {
        if (busy) return;
        removeView(menu); requestLayout(); invalidate();
    }

    private void showMenu() {
        drag.cancel();
        if (menu.getParent() == null) addView(menu, new LayoutParams(-1, -1));
        menu.update(); requestLayout(); invalidate();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (busy) { drag.cancel(); return true; }
        if (menu.getParent() != null) { drag.cancel(); menu.dispatchTouchEvent(event); return true; }
        if (drag.dispatch(event)) return true;
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (busy) return true;
        if (menu.getParent() != null) {
            if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) closeMenu();
            else menu.dispatchKeyEvent(event);
            return true;
        }
        if (drag.captured() && event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) {
            drag.cancel();
            return true;
        }
        if (event.getType() == KeyEvent.DOWN && desktop instanceof DesktopPages) {
            DesktopPages pages = (DesktopPages) desktop;
            if (event.getValue() == KeyEvent.LEFT || event.getValue() == KeyEvent.RIGHT) {
                int requested = pages.currentPage() + (event.getValue() == KeyEvent.RIGHT ? 1 : -1);
                if (drag.captured()) pages.jumpToPage(requested); else pages.showPage(requested);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(1280, w), resolveSize(800, h));
        int width = getMeasuredWidth(), height = getMeasuredHeight();
        desktop.measure(MeasureSpec.makeMeasureSpec(Math.max(1, width - desktopLeft() - 20), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(1, height - 130 - desktopTop()), MeasureSpec.EXACTLY));
        dock.measure(MeasureSpec.makeMeasureSpec(Math.max(1, Math.min(width - 32, dockSlots() * 88 + 24)), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(92, MeasureSpec.EXACTLY));
        if (menu.getParent() != null) menu.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (changed) { chrome = null; drag.cancel(); }
        int width = getWidth(), height = getHeight();
        if (desktopPages() != null) desktopPages().setPaginationCenter(width / 2 - desktopLeft());
        desktop.layout(desktopLeft(), desktopTop(), width - 20, Math.max(desktopTop() + 1, height - 130));
        int dx = (width - dock.getMeasuredWidth()) / 2;
        dock.layout(dx, height - 112, dx + dock.getMeasuredWidth(), height - 20);
        if (menu.getParent() != null) menu.layout(0, 0, width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (chrome == null || chrome.getWidth() != getWidth() || chrome.getHeight() != getHeight()) {
            chrome = new java.awt.image.BufferedImage(Math.max(1, getWidth()), Math.max(1, getHeight()), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = chrome.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new java.awt.Color(0xb8f8faf0, true));
            if (wide()) {
                g.fillRoundRect(40, 112, 280, 192, 28, 28);
                g.fillRoundRect(40, 324, 280, 290, 28, 28);
            }
            if (dock.getChildCount() > 0) {
                g.setColor(new java.awt.Color(0xbfe8efe0, true));
                g.fillRoundRect(dock.getLeft(), dock.getTop(), dock.getWidth(), dock.getHeight(), 32, 32);
            }
            g.dispose();
        }
        if (wallpaper != null) canvas.drawImage(wallpaper, 0, 0, getWidth(), getHeight());
        else {
            if (fallback == null || fallback.getWidth() != getWidth() || fallback.getHeight() != getHeight())
                fallback = DesktopTheme.wallpaper(getWidth(), getHeight());
            canvas.drawImage(fallback, 0, 0, getWidth(), getHeight());
        }
        canvas.drawImage(chrome, 0, 0, getWidth(), getHeight());
        if (wallpaper != null) {
            canvas.fillRect(18, 16, 130, 38, 0xb8f8faf0);
            canvas.fillRect(desktopLeft() + 2, desktopTop() - 44, drag.moving() ? 256 : 170, 36, 0xb8f8faf0);
        }
        DesktopTheme.text(canvas, "山野桌面", 28, 45, 23, DesktopTheme.INK);
        if (drag.moving()) {
            DesktopTheme.text(canvas, "拖动图标 · 边缘停留翻页", desktopLeft() + 12, desktopTop() - 18, 16, DesktopTheme.INK);
            DesktopTheme.text(canvas, "拖入 Dock 固定 · 拖回应用区移除快捷方式 · Esc 取消", Math.max(20, getWidth() / 2 - 180), getHeight() - 118, 13, 0xffe8efe0);
        } else {
            DesktopTheme.text(canvas, "应用", desktopLeft() + 12, desktopTop() - 18, 21, DesktopTheme.INK);
            DesktopTheme.text(canvas, appCount + " 个应用", desktopLeft() + 76, desktopTop() - 18, 14, DesktopTheme.MUTED);
        }
        if (wide()) drawWidgets(canvas);
    }

    private void drawWidgets(Canvas canvas) {
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalTime now = java.time.LocalTime.now();
        DesktopTheme.text(canvas, "今天 · " + today.format(java.time.format.DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)), 62, 147, 16, DesktopTheme.MUTED);
        DesktopTheme.text(canvas, now.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")), 60, 225, 64, DesktopTheme.INK);
        DesktopTheme.text(canvas, "慢下来，开始新的一天。", 62, 275, 16, DesktopTheme.MUTED);
        DesktopTheme.text(canvas, today.format(java.time.format.DateTimeFormatter.ofPattern("yyyy 年 M 月", Locale.CHINA)), 62, 365, 21, DesktopTheme.INK);
        String[] days = {"一", "二", "三", "四", "五", "六", "日"};
        for (int i = 0; i < 7; i++) DesktopTheme.text(canvas, days[i], 64 + i * 34, 405, 14, DesktopTheme.MUTED);
        int start = today.withDayOfMonth(1).getDayOfWeek().getValue() - 1;
        for (int day = 1; day <= today.lengthOfMonth(); day++) {
            int cell = start + day - 1, x = 60 + cell % 7 * 34, y = 420 + cell / 7 * 28;
            if (day == today.getDayOfMonth()) canvas.fillRect(x - 2, y - 2, 28, 26, 0xffd4e7cc);
            DesktopTheme.text(canvas, String.valueOf(day), x + (day < 10 ? 6 : 1), y + 17, 15, DesktopTheme.INK);
        }
    }

    private final class Dock extends ViewGroup {
        Dock(Context context) { super(context); setId("desktop_dock"); }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
            int cell = Math.max(1, (getMeasuredWidth() - 24) / Math.max(1, dockSlots()));
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(84, MeasureSpec.EXACTLY));
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int cell = Math.max(1, (getWidth() - 24) / Math.max(1, dockSlots()));
            int start = (getWidth() - cell * getChildCount()) / 2;
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(start + i * cell, 4, start + (i + 1) * cell, 88);
        }
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (drag.moving() && !busy && menu.getParent() == null && dock.getChildCount() == 0) {
            canvas.fillRect(dock.getLeft(), dock.getTop(), dock.getWidth(), dock.getHeight(), 0xbfe8efe0);
        }
        if (!busy) drag.draw(canvas);
        if (busy) {
            canvas.fillRect(0, 0, getWidth(), getHeight(), 0xeef4f6fa);
            canvas.drawText("正在处理，请稍候…", 24, Math.max(40, getHeight() / 2), 20, 0xff202124);
        }
    }

    private static final class WrappedText extends TextView {
        WrappedText(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            StringBuilder line = new StringBuilder(); int y = getTextSize() + 4;
            for (int i = 0; i < getText().length();) {
                int cp = getText().codePointAt(i); i += Character.charCount(cp);
                String letter = new String(Character.toChars(cp));
                if (cp == '\n' || com.android.graphics.FontManager.measureText(line.toString() + letter, getTextSize()) > getWidth() - 8) {
                    canvas.drawText(line.toString(), 2, y, getTextSize(), 0xff202124);
                    line.setLength(0); y += getTextSize() + 7;
                    if (y > getHeight()) return;
                }
                if (cp != '\n') line.append(letter);
            }
            canvas.drawText(line.toString(), 2, y, getTextSize(), 0xff202124);
        }
    }

    private final class Menu extends ViewGroup {
        private final TextView title, detail;
        private final Button action, cancel;
        private final Actions actions;
        private LauncherActivityInfo selected;
        private int mode;
        private int anchorX, anchorY, anchorHeight, cardX, cardY, cardWidth, cardHeight;
        private boolean outsidePress;

        Menu(Context context, Actions actions) {
            super(context); this.actions = actions; setId("application_menu");
            title = new WrappedText(context); title.setTextSize(22);
            detail = new WrappedText(context); detail.setTextSize(15);
            addView(title, new LayoutParams(-1, -2)); addView(detail, new LayoutParams(-1, -2));
            action = button(context, "app_action", "", () -> {
                if (mode == 1) { mode = 2; update(); }
                else if (mode == 2 && selected != null) actions.change(selected, selected.systemApp ? "disable" : "delete");
            });
            cancel = button(context, "app_cancel", "取消", () -> {
                if (mode == 2) { mode = 1; update(); } else closeMenu();
            });
            for (View view : new View[]{action, cancel}) addView(view, new LayoutParams(-2, -2));
        }

        void update() {
            String verb = selected.systemApp ? "停用" : "删除";
            title.setText((mode == 2 ? "确认" + verb + "：" : "") + selected.label);
            title.setTextSize(mode == 1 ? 15 : 22);
            detail.setText(mode == 2 ? selected.systemApp
                    ? "将停止应用并隐藏入口，安装包和数据保留。可在“设置 → 已停用应用”中恢复。"
                    : "将停止应用并删除安装包，应用数据保留。重新使用需再次安装。"
                    : selected.packageName + (selected.protectedApp ? "\n受保护的系统组件，不能删除或停用。" : ""));
            action.setText(mode == 2 ? "确认" + verb : verb); cancel.setText("取消");
            requestLayout(); invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (mode == 2) canvas.fillRect(0, 0, getWidth(), getHeight(), 0x66000000);
            canvas.fillRect(cardX - 3, cardY + 3, cardWidth + 6, cardHeight + 3, 0x22000000);
            canvas.fillRect(cardX, cardY, cardWidth, cardHeight, 0xfffafbff);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            boolean outside = event.getX() < cardX || event.getX() >= cardX + cardWidth
                    || event.getY() < cardY || event.getY() >= cardY + cardHeight;
            if (event.getAction() == MotionEvent.ACTION_DOWN) outsidePress = outside;
            if (outsidePress) {
                if (event.getAction() == MotionEvent.ACTION_UP) { outsidePress = false; closeMenu(); }
                if (event.getAction() == MotionEvent.ACTION_CANCEL) outsidePress = false;
                return true;
            }
            return super.dispatchTouchEvent(event);
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
            cardWidth = Math.max(1, Math.min(mode == 1 ? 232 : 420, getMeasuredWidth() - 24));
            cardHeight = mode == 1 ? (selected.protectedApp ? 142 : 104) : 250;
            cardX = Math.max(12, Math.min(anchorX, getMeasuredWidth() - cardWidth - 12));
            int below = anchorY + anchorHeight + 8;
            cardY = mode == 2 ? (getMeasuredHeight() - cardHeight) / 2
                    : below + cardHeight <= getMeasuredHeight() - 12 ? below : anchorY - cardHeight - 8;
            cardY = Math.max(12, Math.min(cardY, getMeasuredHeight() - cardHeight - 12));
            if (mode == 2) cardX = (getMeasuredWidth() - cardWidth) / 2;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int cw = cardWidth - 32;
                if (mode == 2 && (child == action || child == cancel)) cw = (cardWidth - 48) / 2;
                int ch = child == title ? (mode == 1 ? 28 : 62) : child == detail ? 100 : 44;
                child.measure(MeasureSpec.makeMeasureSpec(Math.max(1, cw), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
            }
            return;
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(0, 0, 0, 0);
            int x = cardX + 16, right = cardX + cardWidth - 16;
            title.layout(x, cardY + 12, right, cardY + 12 + title.getMeasuredHeight());
            if (mode == 1) {
                if (selected.protectedApp) detail.layout(x, cardY + 44, right, cardY + cardHeight - 8);
                else action.layout(x, cardY + 48, right, cardY + 92);
            } else {
                detail.layout(x, cardY + 78, right, cardY + 178);
                cancel.layout(x, cardY + 190, x + cancel.getMeasuredWidth(), cardY + 234);
                if (!selected.protectedApp) action.layout(right - action.getMeasuredWidth(), cardY + 190, right, cardY + 234);
            }
            return;
        }
    }
}
