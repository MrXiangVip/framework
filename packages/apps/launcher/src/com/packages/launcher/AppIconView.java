package com.packages.launcher;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.pm.LauncherActivityInfo;
import com.android.util.Log;
import com.android.view.View;
import com.android.view.MotionEvent;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Icon and label from the target APK; no target application classes are loaded. */
final class AppIconView extends View {
    private final LauncherActivityInfo info;
    String componentId() { return info.activityName; }
    private BufferedImage image;
    private BufferedImage tile;
    private boolean dockStyle;
    void setDockStyle() { dockStyle = true; }
    int iconSize() { return Math.max(0, Math.min(dockStyle ? 48 : 76, Math.min(getWidth() - 20, getHeight() - (dockStyle ? 28 : 30)))); }
    boolean hitContent(int x, int y) {
        int halfWidth = Math.min(getWidth() / 2, Math.max(iconSize() / 2 + 8,
                (int) com.android.graphics.FontManager.measureText(info.label, dockStyle ? 12 : 15) / 2 + 6));
        return x >= getWidth() / 2 - halfWidth && x < getWidth() / 2 + halfWidth
                && y >= iconTop() - 6 && y < Math.min(getHeight(), iconTop() + iconSize() + 28);
    }
    int iconTop() { return Math.max(4, (getHeight() - iconSize() - (dockStyle ? 20 : 26)) / 2); }


    AppIconView(Context context, LauncherActivityInfo info) {
        super(context);
        this.info = info;
        setId(info.activityName);
        String path = info.iconPath;
        if (path.startsWith("@drawable/")) path = "res/drawable/" + path.substring(10) + ".png";
        if (!path.isEmpty()) {
            try (ZipFile apk = new ZipFile(info.apkPath)) {
                ZipEntry entry = apk.getEntry(path);
                if (entry == null) throw new IllegalArgumentException("Missing " + path);
                try (InputStream input = apk.getInputStream(entry)) { image = ImageIO.read(input); }
            } catch (Exception e) { Log.w("Cannot load icon for " + info.packageName + ": " + e.getMessage()); }
        }
    }

    private Runnable contextMenu;
    private boolean rightPressed;
    void onContextMenu(Runnable action) { contextMenu = action; }

    @Override protected boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_CANCEL) rightPressed = false;
        if (event.getButton() == 3 && contextMenu != null) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) rightPressed = true;
            if (event.getAction() == MotionEvent.ACTION_UP) {
                boolean show = rightPressed && event.getX() >= 0 && event.getY() >= 0
                        && event.getX() < getWidth() && event.getY() < getHeight();
                rightPressed = false;
                if (show) contextMenu.run();
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(156, widthSpec), resolveSize(180, heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (isPressed()) canvas.fillRect(4, 4, getWidth() - 8, getHeight() - 8, 0x44ffffff);
        int size = iconSize();
        int x = (getWidth() - size) / 2, y = iconTop();
        if (size <= 0) return;
        if (tile == null || tile.getWidth() != size) {
            int[] palette = {0xff477c84, 0xffb87962, 0xff748b53, 0xff7883aa, 0xffb19850, 0xff628c76};
            tile = DesktopTheme.panel(size, size, image != null ? 0xddffffff : palette[Math.floorMod(info.packageName.hashCode(), palette.length)], Math.max(12, size / 3));
        }
        canvas.drawImage(tile, x, y + 2, size, size);
        if (image != null) {
            double scale = Math.min((double) size / image.getWidth(), (double) size / image.getHeight());
            int w = (int) (image.getWidth() * scale), h = (int) (image.getHeight() * scale);
            canvas.drawImage(image, x + (size - w) / 2, y + (size - h) / 2, w, h);
        } else {

            String initial = info.label.isEmpty() ? "?" : info.label.substring(0, info.label.offsetByCodePoints(0, 1));
            int font = dockStyle ? 24 : 34;
            int width = (int) com.android.graphics.FontManager.measureText(initial, font);
            canvas.drawText(initial, (getWidth() - width) / 2, y + size / 2 + font / 3, font, 0xffffffff);
        }
        String label = info.label;
        int labelSize = dockStyle ? 12 : 15;
        int available = Math.max(0, getWidth() - 12);
        if (com.android.graphics.FontManager.measureText(label, labelSize) > available) {
            while (!label.isEmpty() && com.android.graphics.FontManager.measureText(label + "...", labelSize) > available)
                label = label.substring(0, label.offsetByCodePoints(label.length(), -1));
            label += "...";
        }
        drawCentered(canvas, label, Math.min(getHeight() - 5, y + size + (dockStyle ? 18 : 24)), labelSize);
    }

    private void drawCentered(Canvas canvas, String text, int baseline, int size) {
        int width = (int) com.android.graphics.FontManager.measureText(text, size);
        int labelWidth = Math.min(getWidth(), width + 12);
        canvas.fillRect((getWidth() - labelWidth) / 2, baseline - size - 2, labelWidth, size + 7, 0xb8f8faf0);
        canvas.drawText(text, (getWidth() - width) / 2, baseline, size, 0xff202124);
    }
}
