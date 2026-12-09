package com.packages.launcher;

import com.android.graphics.Canvas;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** Procedural vector scenery: no external wallpaper or network dependency. */
final class DesktopTheme {
    static final int INK = 0xff193e3c, MUTED = 0xff52716a;
    static BufferedImage wallpaper(int width, int height) {
        return com.android.wallpaper.WallpaperRenderer.builtin("mountain", width, height);
    }
    static BufferedImage panel(int width, int height, int color, int radius) {
        BufferedImage image = new BufferedImage(Math.max(1, width), Math.max(1, height), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(color, true)); g.fillRoundRect(0, 0, width, height, radius, radius);
        g.dispose(); return image;
    }
    static void text(Canvas canvas, String text, int x, int y, int size, int color) {
        canvas.drawText(text, x, y, size, color);
    }
}
