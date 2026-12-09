package com.packages.launcher;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.view.MotionEvent;
import com.android.view.View;
import com.android.view.ViewGroup;
import com.android.widget.Button;
import com.android.widget.GridLayout;
import com.android.widget.TextView;
import java.util.List;

/** Persistent page grids share one horizontal track; only visible grids are drawn. */
final class DesktopPages extends ViewGroup {
    final Button previous, next;
    final TextView indicator;
    private final List<GridLayout> pages;
    private final int applicationCount;
    private boolean wallpaperContrast;
    void setWallpaperContrast(boolean value) { wallpaperContrast = value; invalidate(); }
    private int paginationCenter = -1;
    void setPaginationCenter(int x) { paginationCenter = x; }
    private int page, downX, downY, lastX, offset;
    private boolean tracking, dragging, vertical, settling;
    private long lastSample, animationStart;
    private double velocity;
    private int animationFrom, animationTo, targetPage;
    private static final long SNAP_NANOS = 200000000L;

    DesktopPages(Context context, List<GridLayout> pages) {
        super(context);
        if (pages.isEmpty()) throw new IllegalArgumentException("At least one page required");
        this.pages = pages;
        int count = 0;
        for (GridLayout grid : pages) for (int i = 0; i < grid.getChildCount(); i++)
            if (grid.getChildAt(i) instanceof AppIconView) count++;
        applicationCount = count;

        for (GridLayout grid : pages) addView(grid, new LayoutParams(-1, -1));
        previous = new PageButton(context); previous.setId("previous_page"); previous.setText("<");
        next = new PageButton(context); next.setId("next_page"); next.setText(">");
        indicator = new TextView(context) {
            @Override protected void onDraw(Canvas canvas) {
                int textWidth = (int) Math.ceil(com.android.graphics.FontManager.measureText(getText(), getTextSize()));
                canvas.drawText(getText(), (getWidth() - textWidth) / 2, 26, getTextSize(), DesktopTheme.INK);
            }
        }; indicator.setId("page_indicator"); indicator.setTextColor(DesktopTheme.INK);
        if (pages.size() > 1) {
            addView(previous, new LayoutParams(72, 44));
            addView(indicator, new LayoutParams(120, 44));
            addView(next, new LayoutParams(72, 44));
        }
        previous.setOnClickListener(v -> showPage(page - 1));
        next.setOnClickListener(v -> showPage(page + 1));
        updateIndicator();
    }

    private static final class PageButton extends Button {
        PageButton(Context context) { super(context); mBackground = null; }
        @Override protected void onDraw(Canvas canvas) {
            if (isPressed()) canvas.fillRect(0, 0, getWidth(), getHeight(), 0x44ffffff);
            canvas.drawText(getText(), getWidth() / 2 - 5, 29, 22, DesktopTheme.INK);
        }
    }

    int currentPage() { return page; }
    int pageCount() { return pages.size(); }
    void jumpToPage(int requested) {
        super.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
        tracking = dragging = vertical = settling = false;
        page = Math.max(0, Math.min(requested, pages.size() - 1)); offset = 0;
        layoutPages(); updateIndicator(); invalidate();
    }
    AppIconView iconAt(int x, int y) {
        if (settling || y < 0 || y >= contentHeight() || x < 0 || x >= getWidth()) return null;
        GridLayout grid = pages.get(page);
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            if (child instanceof AppIconView && ((AppIconView) child).hitContent(x - child.getLeft(), y - child.getTop())) return (AppIconView) child;
        }
        return null;
    }
    int dropIndex(int x, int y) {
        if (settling || y < 0 || y >= contentHeight()) return -1;
        GridLayout grid = pages.get(page);
        if (!(grid instanceof DesktopGrid)) return -1;
        int slot = ((DesktopGrid) grid).slotAt(x, y);
        return slot < 0 || applicationCount == 0 ? -1
                : Math.min(applicationCount - 1, page * DesktopLayout.PAGE_SIZE + slot);
    }
    int[] dropBounds(int index) {
        return ((DesktopGrid) pages.get(page)).slotBounds(index - page * DesktopLayout.PAGE_SIZE);
    }
    boolean isSettling() { return settling; }
    void showPage(int requested) {
        if (settling) return;
        startSettle(Math.max(0, Math.min(requested, pages.size() - 1)));
    }
    private void updateIndicator() { indicator.setText((page + 1) + " / " + pages.size()); }
    private void startSettle(int target) {
        tracking = dragging = false;
        targetPage = target;
        animationFrom = offset;
        animationTo = (page - target) * getWidth();
        animationStart = System.nanoTime();
        settling = animationFrom != animationTo;
        if (!settling) finishSettle();
        invalidate();
    }
    private void finishSettle() {
        page = targetPage; offset = 0; settling = false;
        layoutPages(); updateIndicator();
    }
    // Draw-driven animation stays on the UI thread and needs no timer/worker lifecycle.
    void advanceAnimation(long now) {
        if (!settling) return;
        double t = Math.min(1, Math.max(0, (now - animationStart) / (double) SNAP_NANOS));
        double eased = 1 - Math.pow(1 - t, 3);
        offset = (int) Math.round(animationFrom + (animationTo - animationFrom) * eased);
        if (t >= 1) finishSettle(); else layoutPages();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getAction();
        // A settling track cannot deliver taps to moving icons.
        if (settling) {
            if (action == MotionEvent.ACTION_CANCEL) { finishSettle(); invalidate(); }
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            tracking = pages.size() > 1 && event.getButton() == 1
                    && event.getY() >= 0 && event.getY() < contentHeight();
            dragging = vertical = false;
            downX = lastX = event.getX(); downY = event.getY();
            lastSample = System.nanoTime(); velocity = 0;
            boolean handled = super.dispatchTouchEvent(event);
            return tracking || handled;
        }
        if (!tracking) return super.dispatchTouchEvent(event);
        int dx = event.getX() - downX, dy = event.getY() - downY;
        long now = System.nanoTime();
        long elapsed = now - lastSample;
        if (elapsed > 0 && event.getX() != lastX) velocity = (event.getX() - lastX) * 1e9 / elapsed;
        // An UP at the last MOVE coordinate retains recent velocity, but not a stale fling.
        if (event.getX() != lastX) { lastX = event.getX(); lastSample = now; }
        if (!dragging && !vertical && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            if (Math.abs(dy) > 12 && Math.abs(dy) >= Math.abs(dx)) {
                vertical = true;
                super.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
            } else if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy)) {
                dragging = true;
                super.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
            }
        }
        if (dragging) {
            boolean edge = dx > 0 && page == 0 || dx < 0 && page == pages.size() - 1;
            offset = Math.max(-getWidth(), Math.min(getWidth(), edge ? dx / 4 : dx));
            layoutPages(); invalidate();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean far = Math.abs(dx) >= Math.max(48, getWidth() / 6);
                boolean fling = Math.abs(dx) >= 40 && now - lastSample < 100000000L
                        && Math.abs(velocity) >= 650 && velocity * dx > 0;
                int target = page;
                if (action == MotionEvent.ACTION_UP && (far || fling))
                    target = Math.max(0, Math.min(pages.size() - 1, page + (dx < 0 ? 1 : -1)));
                startSettle(target);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) tracking = false;
        super.dispatchTouchEvent(event);
        return true;
    }

    private int contentHeight() { return Math.max(0, getHeight() - (pages.size() > 1 ? 40 : 0)); }
    private void layoutPages() {
        for (int i = 0; i < pages.size(); i++) {
            int x = (i - page) * getWidth() + offset;
            pages.get(i).layout(x, 0, x + getWidth(), contentHeight());
        }
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        advanceAnimation(System.nanoTime());
        canvas.save(); canvas.clipRect(0, 0, getWidth(), contentHeight());
        for (GridLayout grid : pages)
            if (grid.getRight() > 0 && grid.getLeft() < getWidth()) drawChild(canvas, grid, 0);
        canvas.restore();
        if (pages.size() > 1) {
            if (wallpaperContrast) for (View control : new View[]{previous, indicator, next}) {
                int inset = control == indicator ? 28 : 16;
                canvas.fillRect(control.getLeft() + inset, control.getTop() + 2,
                        Math.max(1, control.getWidth() - inset * 2), control.getHeight() - 4, 0xb8f8faf0);
            }
            drawChild(canvas, previous, 0); drawChild(canvas, indicator, 0); drawChild(canvas, next, 0);
        }
        if (settling) invalidate();
    }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(600, widthSpec), resolveSize(800, heightSpec));
        int h = Math.max(0, getMeasuredHeight() - (pages.size() > 1 ? 40 : 0));
        for (GridLayout grid : pages) grid.measure(
                MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        if (pages.size() > 1) for (View child : new View[]{previous, indicator, next})
            child.measure(MeasureSpec.makeMeasureSpec(Math.min(child.getLayoutParams().width, getMeasuredWidth() / 3), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(36, MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (changed && (dragging || settling)) {
            super.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
            tracking = dragging = false;
            if (settling) page = targetPage;
            settling = false; offset = 0; updateIndicator();
        }
        layoutPages();
        if (pages.size() > 1) {
            int y = contentHeight() + 2;
            previous.layout(12, y, 12 + previous.getMeasuredWidth(), y + 36);
            int x = (paginationCenter < 0 ? getWidth() / 2 : paginationCenter) - indicator.getMeasuredWidth() / 2;
            indicator.layout(x, y, x + indicator.getMeasuredWidth(), y + 36);
            next.layout(getWidth() - 12 - next.getMeasuredWidth(), y, getWidth() - 12, y + 36);
        }
    }
}
