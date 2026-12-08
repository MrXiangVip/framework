package com.packages.launcher;

import com.android.graphics.Canvas;
import com.android.view.*;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;

/** One pointer gesture, owned entirely by the UI thread. No layout mutations before a valid UP. */
final class DesktopDrag {
    private static final long EDGE_DELAY = 600000000L;
    private final LauncherSurface surface;
    private AppIconView source;
    private boolean fromDock, moving;
    private int downX, downY, x, y, edge;
    private long edgeSince;
    private BufferedImage ghost;

    DesktopDrag(LauncherSurface surface) { this.surface = surface; }
    boolean captured() { return source != null; }
    boolean moving() { return moving; }
    void cancel() { source = null; ghost = null; moving = false; edge = 0; surface.invalidate(); }
    boolean dispatch(MotionEvent event) {
        int action = event.getAction();
        if (action == MotionEvent.ACTION_CANCEL) {
            boolean handled = captured(); cancel(); return handled;
        }
        if (event.getButton() != 1) {
            if (captured()) { cancel(); return true; }
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            cancel();
            DesktopPages pages = surface.desktopPages();
            ViewGroup dock = surface.dockView();
            fromDock = inside(dock, event.getX(), event.getY());
            if (fromDock) {
                for (int i = 0; i < dock.getChildCount(); i++) {
                    View child = dock.getChildAt(i);
                    if (child instanceof AppIconView && ((AppIconView) child).hitContent(event.getX() - dock.getLeft() - child.getLeft(), event.getY() - dock.getTop() - child.getTop())) source = (AppIconView) child;
                }
            } else if (pages != null) source = pages.iconAt(event.getX() - pages.getLeft(), event.getY() - pages.getTop());
            if (source == null) return false;
            downX = x = event.getX(); downY = y = event.getY();
            return true;
        }
        if (!captured()) return false;
        x = event.getX(); y = event.getY();
        if (action == MotionEvent.ACTION_MOVE && !moving && Math.max(Math.abs(x - downX), Math.abs(y - downY)) >= 8) {
            moving = true;
            ghost = new BufferedImage(Math.max(1, source.getWidth()), Math.max(1, source.getHeight()), BufferedImage.TYPE_INT_ARGB);
            try (Canvas canvas = new Canvas(ghost)) { source.draw(canvas); }
            // Float the icon alone, keeping the destination label readable.
            int size = source.iconSize();
            if (size > 0) ghost = ghost.getSubimage((ghost.getWidth() - size) / 2, source.iconTop(),
                    size, Math.min(size + 3, ghost.getHeight() - source.iconTop()));
        }
        if (action == MotionEvent.ACTION_UP) {
            String id = source.componentId(); boolean dockSource = fromDock;
            boolean dockTarget = inside(surface.dockView(), x, y);
            int index = targetIndex(dockTarget);
            AppIconView clicked = source;
            boolean tap = !moving && Math.max(Math.abs(x - downX), Math.abs(y - downY)) < 8;
            boolean commit = moving && index >= 0;
            cancel();
            if (commit) surface.commitDrop(id, dockSource, dockTarget, index);
            else if (tap) clicked.performClick();
        } else {
            advance(System.nanoTime()); surface.invalidate();
        }
        return true;
    }
    private int targetIndex(boolean dockTarget) {
        if (dockTarget) {
            ViewGroup dock = surface.dockView();
            if (dock.getChildCount() == 0) return 0;
            int cell = Math.max(1, dock.getChildAt(0).getWidth());
            int start = dock.getChildAt(0).getLeft();
            // The right padding appends a shortcut without a persistent empty slot.
            return Math.max(0, Math.min(dock.getChildCount(), (x - dock.getLeft() - start) / cell));
        }
        DesktopPages pages = surface.desktopPages();
        return pages == null ? -1 : pages.dropIndex(x - pages.getLeft(), y - pages.getTop());
    }
    /** Draw-driven edge dwell is also callable with a deterministic clock in gesture tests. */
    void advance(long now) {
        if (!moving) return;
        DesktopPages pages = surface.desktopPages();
        int direction = 0;
        if (pages != null && y >= pages.getTop() && y < pages.getBottom()
                && x >= pages.getLeft() && x < pages.getRight()) {
            if (x < pages.getLeft() + 28 && pages.currentPage() > 0) direction = -1;
            if (x >= pages.getRight() - 28 && pages.currentPage() + 1 < pages.pageCount()) direction = 1;
        }
        if (direction != edge) { edge = direction; edgeSince = now; }
        if (edge != 0 && now - edgeSince >= EDGE_DELAY) {
            pages.jumpToPage(pages.currentPage() + edge); edge = 0; edgeSince = now;
        }
    }
    void draw(Canvas canvas) {
        if (!moving) return;
        advance(System.nanoTime());
        boolean dockTarget = inside(surface.dockView(), x, y);
        int index = targetIndex(dockTarget);
        if (index >= 0) {
            int left, top, width, height;
            if (dockTarget) {
                ViewGroup dock = surface.dockView();
                width = Math.max(1, (dock.getWidth() - 24) / surface.dockSlots()); height = dock.getHeight() - 8;
                left = dock.getLeft() + (dock.getWidth() - surface.dockSlots() * width) / 2
                        + Math.min(index, surface.dockSlots() - 1) * width; top = dock.getTop() + 4;
            } else {
                DesktopPages pages = surface.desktopPages(); int[] bounds = pages.dropBounds(index);
                left = pages.getLeft() + bounds[0]; top = pages.getTop() + bounds[1];
                width = bounds[2] - bounds[0]; height = bounds[3] - bounds[1];
            }
            canvas.fillRect(left + 3, top + 3, Math.max(1, width - 6), Math.max(1, height - 6), 0x44fff7ce);
            canvas.strokeRect(left + 3, top + 3, Math.max(1, width - 6), Math.max(1, height - 6), 0xfff9f1be);
        }
        if (ghost != null) canvas.drawImage(ghost, AffineTransform.getTranslateInstance(
                x - ghost.getWidth() / 2 + 12, y - ghost.getHeight() / 2 - 14), 255);
        if (edge != 0) {
            DesktopPages pages = surface.desktopPages();
            canvas.fillRect(edge < 0 ? pages.getLeft() : pages.getRight() - 28, pages.getTop(), 28, pages.getHeight(), 0x55fff5cd);
            surface.invalidate();
        }
    }
    private static boolean inside(View view, int x, int y) {
        return x >= view.getLeft() && x < view.getRight() && y >= view.getTop() && y < view.getBottom();
    }
}
