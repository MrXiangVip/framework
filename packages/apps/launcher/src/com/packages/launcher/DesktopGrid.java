package com.packages.launcher;

import com.android.content.Context;
import com.android.view.View;
import com.android.widget.GridLayout;

/** Nine stable positions per page; sparse pages never enlarge their icons. */
final class DesktopGrid extends GridLayout {
    DesktopGrid(Context context) { super(context); }
    int[] slotBounds(int slot) {
        int cellHeight = Math.max(1, Math.min(164, getHeight() / 3));
        int column = Math.max(0, Math.min(8, slot)) % 3, row = Math.max(0, Math.min(8, slot)) / 3;
        return new int[]{column * getWidth() / 3, row * cellHeight,
                (column + 1) * getWidth() / 3, (row + 1) * cellHeight};
    }
    int slotAt(int x, int y) {
        if (x < 0 || x >= getWidth() || y < 0 || y >= getHeight()) return -1;
        int row = y / Math.max(1, Math.min(164, getHeight() / 3));
        return row >= 3 ? 8 : row * 3 + Math.min(2, x * 3 / Math.max(1, getWidth()));
    }
    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w), height = MeasureSpec.getSize(h);
        setMeasuredDimension(width, height);
        int cellWidth = Math.max(1, width / 3), cellHeight = Math.max(1, Math.min(164, height / 3));
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int x = i % 3 * getWidth() / 3, y = i / 3 * child.getMeasuredHeight();
            child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
        }
    }
}
