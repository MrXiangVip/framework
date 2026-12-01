package com.android.policy;


import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.view.View;
import com.android.view.ViewGroup;
import com.android.widget.FrameLayout;
import com.android.graphics.FontManager;
import com.android.os.Handler;
import java.util.ArrayList;
import java.util.List;


import static com.android.view.ViewGroup.LayoutParams.MATCH_PARENT;

public class DecorView extends FrameLayout {
    private PhoneWindow mWindow;
    ViewGroup mContentRoot;
    private Object toastOwner;
    private String toastText;
    private Handler toastHandler;

    /** Internal Toast host; callers must use the UI thread. */
    public void showToast(Object owner, String text, long durationMillis) {
        if (toastHandler == null) toastHandler = new Handler(message -> {
            hideToast(message.obj);
            return true;
        });
        toastHandler.removeMessages(0);
        toastOwner = owner;
        toastText = text;
        invalidate();
        toastHandler.sendMessageDelayed(toastHandler.obtainMessage(0, owner), durationMillis);
    }

    public void hideToast(Object owner) {
        if (toastOwner == owner) clearToast();
    }

    public void clearToast() {
        if (toastHandler != null) toastHandler.removeMessages(0);
        toastOwner = null;
        toastText = null;
        invalidate();
    }

    private void drawToast(Canvas canvas) {
        if (toastText == null || getWidth() <= 0 || getHeight() <= 0) return;
        final int size = 20, lineHeight = 28;
        int padding = Math.min(12, Math.min(getWidth(), getHeight()) / 4);
        int maxWidth = Math.max(1, getWidth() - 2 * padding - 32);
        int maxLines = Math.max(1, Math.min(4, (getHeight() - 2 * padding) / lineHeight));
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int offset = 0; offset < toastText.length();) {
            int cp = toastText.codePointAt(offset);
            String next = new String(Character.toChars(cp));
            if (cp == '\n' || (line.length() > 0
                    && FontManager.measureText(line.toString() + next, size) > maxWidth)) {
                lines.add(line.toString());
                line.setLength(0);
                if (lines.size() == maxLines) {
                    String last = lines.remove(lines.size() - 1);
                    while (!last.isEmpty() && FontManager.measureText(last + "…", size) > maxWidth)
                        last = last.substring(0, last.offsetByCodePoints(last.length(), -1));
                    lines.add(last + "…");
                    break;
                }
            }
            if (cp != '\n') line.append(next);
            offset += Character.charCount(cp);
        }
        if (lines.size() < maxLines) lines.add(line.toString());
        int textWidth = 0;
        for (String value : lines)
            textWidth = Math.max(textWidth, (int) Math.ceil(FontManager.measureText(value, size)));
        int width = Math.min(getWidth(), textWidth + padding * 2);
        int height = Math.min(getHeight(), lines.size() * lineHeight + padding * 2);
        int x = (getWidth() - width) / 2;
        int y = Math.max(0, getHeight() - height - 48);
        canvas.save();
        try {
            canvas.clipRect(x, y, width, height);
            canvas.fillRect(x, y, width, height, 0xe6333333);
            for (int i = 0; i < lines.size(); i++) {
                String value = lines.get(i);
                int tx = x + (width - (int) Math.ceil(FontManager.measureText(value, size))) / 2;
                canvas.drawText(value, tx, y + padding + size + i * lineHeight, size, 0xffffffff);
            }
        } finally { canvas.restore(); }
    }

    DecorView(Context context, int featureId, PhoneWindow window,
              LayoutParams params) {
        super(context);
        setWindow(window);

    }
    ViewGroup createContentRoot() {
        if (mContentRoot == null) {
            mContentRoot = new FrameLayout(getContext());
            addView(mContentRoot, 0, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        return mContentRoot;
    }
	
    void setWindow(PhoneWindow phoneWindow) {
        mWindow = phoneWindow;

    }

    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

    }

    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

    }

    public void draw(Canvas canvas) {
        super.draw(canvas);
        drawToast(canvas);
    }

    public void onDraw(Canvas c) {
        super.onDraw(c);
    }
}
