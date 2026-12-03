package com.packages.launcher;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.pm.LauncherActivityInfo;
import com.android.view.*;
import com.android.widget.*;
import java.util.*;

/** Desktop, recovery entry and a modal application menu; all coordinates stay in this window. */
final class LauncherSurface extends ViewGroup {
    interface Actions {
        void disabled();
        void change(LauncherActivityInfo app, String action);
    }
    private View desktop;
    private final Button disabled, refresh;
    private final Menu menu;
    boolean busy;

    LauncherSurface(Context context, Actions actions, Runnable reload) {
        super(context);
        disabled = button(context, "disabled_apps", "已停用应用", actions::disabled);
        refresh = button(context, "refresh_apps", "刷新", reload);
        menu = new Menu(context, actions);
        addView(disabled, new LayoutParams(-2, -2)); addView(refresh, new LayoutParams(-2, -2));
        TextView loading = new TextView(context); loading.setText("正在读取应用…"); setDesktop(loading);
    }

    private Button button(Context context, String id, String text, Runnable action) {
        Button button = new Button(context); button.setId(id); button.setText(text);
        button.setTextSize(17);
        button.setOnClickListener(v -> { if (!busy) action.run(); }); return button;
    }

    void setDesktop(View view) {
        if (desktop != null) removeView(desktop);
        desktop = view; addView(view, 0, new LayoutParams(-1, -1));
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
                int size = Math.max(0, Math.min(112, Math.min(anchor.getWidth() - 24, anchor.getHeight() - 52)));
                menu.anchorY += Math.max(8, (anchor.getHeight() - size - 30) / 2);
                menu.anchorHeight = size + 30;
            }
        }
        menu.selected = app; menu.mode = 1; showMenu();
    }

    void showDisabled(List<LauncherActivityInfo> entries) {
        menu.entries = entries; menu.page = 0; menu.mode = 3; menu.selected = null; showMenu();
    }

    void closeMenu() {
        if (busy) return;
        removeView(menu); requestLayout(); invalidate();
    }

    private void showMenu() {
        if (menu.getParent() == null) addView(menu, new LayoutParams(-1, -1));
        menu.update(); requestLayout(); invalidate();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (busy) return true;
        if (menu.getParent() != null) { menu.dispatchTouchEvent(event); return true; }
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (busy) return true;
        if (menu.getParent() != null) {
            if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) closeMenu();
            else menu.dispatchKeyEvent(event);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(640, w), resolveSize(800, h));
        desktop.measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, getMeasuredHeight() - 54), MeasureSpec.EXACTLY));
        for (View view : new View[]{disabled, refresh}) view.measure(
                MeasureSpec.makeMeasureSpec(Math.max(1, getMeasuredWidth() / 2 - 12), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY));
        if (menu.getParent() != null) menu.measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        desktop.layout(0, 0, getWidth(), Math.max(0, getHeight() - 54));
        disabled.layout(8, getHeight() - 46, getWidth() / 2 - 4, getHeight() - 6);
        refresh.layout(getWidth() / 2 + 4, getHeight() - 46, getWidth() - 8, getHeight() - 6);
        if (menu.getParent() != null) menu.layout(0, 0, getWidth(), getHeight());
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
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
        private final Button action, cancel, previous, next;
        private final Button[] rows = new Button[4];
        private final Actions actions;
        private List<LauncherActivityInfo> entries = Collections.emptyList();
        private LauncherActivityInfo selected;
        private int mode, page, rowCount = 4;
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
            previous = button(context, "disabled_previous", "上一页", () -> { if (page > 0) { page--; update(); } });
            next = button(context, "disabled_next", "下一页", () -> { if ((page + 1) * rowCount < entries.size()) { page++; update(); } });
            for (View view : new View[]{action, cancel, previous, next}) addView(view, new LayoutParams(-2, -2));
            for (int i = 0; i < rows.length; i++) {
                final int row = i;
                rows[i] = button(context, "disabled_row_" + i, "", () -> {
                    int index = page * rowCount + row;
                    if (index < entries.size()) actions.change(entries.get(index), "enable");
                });
                addView(rows[i], new LayoutParams(-2, -2));
            }
        }

        void update() {
            if (mode == 3) {
                title.setText("已停用应用");
                detail.setText(entries.isEmpty() ? "没有已停用的应用" : "点击应用重新启用 · " + (page + 1) + "/" + ((entries.size() + rowCount - 1) / rowCount));
                for (int i = 0; i < rows.length; i++) {
                    int index = page * rowCount + i;
                    rows[i].setText(index < entries.size() ? "启用：" + entries.get(index).label : "");
                }
                cancel.setText("返回桌面");
            } else {
                String verb = selected.systemApp ? "停用" : "删除";
                title.setText((mode == 2 ? "确认" + verb + "：" : "") + selected.label);
                title.setTextSize(mode == 1 ? 15 : 22);
                detail.setText(mode == 2 ? selected.systemApp
                        ? "将停止应用并隐藏入口，安装包和数据保留。可在“已停用应用”中恢复。"
                        : "将停止应用并删除安装包，应用数据保留。重新使用需再次安装。"
                        : selected.packageName + (selected.protectedApp ? "\n受保护的系统组件，不能删除或停用。" : ""));
                action.setText(mode == 2 ? "确认" + verb : verb); cancel.setText("取消");
            }
            requestLayout(); invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (mode == 3) canvas.fillRect(0, 0, getWidth(), getHeight(), 0xfff4f6fa);
            else {
                if (mode == 2) canvas.fillRect(0, 0, getWidth(), getHeight(), 0x66000000);
                canvas.fillRect(cardX - 3, cardY + 3, cardWidth + 6, cardHeight + 3, 0x22000000);
                canvas.fillRect(cardX, cardY, cardWidth, cardHeight, 0xfffafbff);
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (mode == 3) return super.dispatchTouchEvent(event);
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
            if (mode != 3) {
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
            title.setTextSize(22);
            int width = Math.max(1, getMeasuredWidth() - 40);
            int titleHeight = getMeasuredHeight() < 600 ? 52 : 72;
            int detailHeight = getMeasuredHeight() < 600 ? 72 : 130;
            int availableRows = Math.max(1, Math.min(rows.length,
                    (getMeasuredHeight() - titleHeight - detailHeight - 144) / 50));
            if (availableRows != rowCount) {
                rowCount = availableRows; page = Math.min(page, Math.max(0, (entries.size() - 1) / rowCount));
                update();
            }
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(child == title ? titleHeight : child == detail ? detailHeight : 44, MeasureSpec.EXACTLY));
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(0, 0, 0, 0);
            if (mode != 3) {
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
            int x = Math.min(20, getWidth() / 10), width = Math.max(0, getWidth() - x * 2);
            int y = getHeight() < 600 ? 12 : 70;
            title.layout(x, y, x + width, y + title.getMeasuredHeight());
            y += title.getMeasuredHeight() + 4;
            detail.layout(x, y, x + width, y + detail.getMeasuredHeight());
            y += detail.getMeasuredHeight() + 10;
            if (mode == 3) {
                int count = Math.min(rowCount, Math.max(0, entries.size() - page * rowCount));
                for (int i = 0; i < count; i++) rows[i].layout(x, y + i * 50, x + width, y + i * 50 + 44);
                y += count * 50;
                if (entries.size() > rowCount) {
                    previous.layout(x, y, getWidth() / 2 - 4, y + 44);
                    next.layout(getWidth() / 2 + 4, y, x + width, y + 44);
                    y += 54;
                }
                y = Math.min(y + 8, Math.max(0, getHeight() - 54));
                cancel.layout(x, y, x + width, y + 44);
            } else {
                y = Math.min(y, Math.max(0, getHeight() - 112));
                if (!selected.protectedApp) action.layout(x, y, x + width, y + 44);
                y = Math.min(y + 56, Math.max(0, getHeight() - 54));
                cancel.layout(x, y, x + width, y + 44);
            }
        }
    }
}
