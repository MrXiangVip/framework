package com.android.wallpaper;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** Shared procedural scenery used by Settings previews and the desktop. */
public final class WallpaperRenderer {
    private WallpaperRenderer() {}
    public static BufferedImage builtin(String id, int width, int height) {
        BufferedImage image = new BufferedImage(Math.max(1, width), Math.max(1, height), BufferedImage.TYPE_INT_RGB);
        if (AnimatedWallpaper.supports(id)) {
            new AnimatedWallpaper(id, width, height).render(image, 0); return image;
        }
        int[] colors = "dusk".equals(id)
                ? new int[]{0x666e9e,0xefc7b3,0xffdfb5,0xb2a6b3,0x89869f,0x666b8d,0x4e5479,0x373f66}
                : "ocean".equals(id)
                ? new int[]{0x9ccedb,0xe2f0df,0xfff7da,0xa8c7ca,0x7eafb7,0x568b9d,0x396a83,0x285269}
                : new int[]{0xb6d6c7,0xefe8bd,0xfff5cd,0xc4cba3,0x94b29b,0x638e7d,0x3e7368,0x275e58};
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(width / 1280.0, height / 800.0);
        g.setPaint(new GradientPaint(0, 0, new Color(colors[0]), 0, 800, new Color(colors[1])));
        g.fillRect(0, 0, 1280, 800);
        g.setColor(new Color(colors[2]));
        // Keep the sun circular when the desktop changes aspect ratio.
        g.fill(new Ellipse2D.Double(908, 75, 154, 154.0 * width * 800 / (1280.0 * Math.max(1, height))));
        mountain(g, colors[3], new int[]{0,150,300,480,650,810,960,1130,1280}, new int[]{470,350,460,280,440,350,470,290,390});
        mountain(g, colors[4], new int[]{0,130,260,430,620,790,980,1120,1280}, new int[]{570,420,550,450,600,460,560,400,510});
        mountain(g, colors[5], new int[]{0,170,360,550,760,970,1140,1280}, new int[]{660,560,650,550,700,580,520,610});
        mountain(g, colors[6], new int[]{0,170,380,600,820,1040,1280}, new int[]{720,650,740,640,760,650,730});
        g.setColor(new Color(colors[7]));
        for (int i = 0; i < 22; i++) {
            int x = i * 67 - 25, y = 728 + (i * 23 % 47), h = 34 + (i * 19 % 46);
            Path2D tree = new Path2D.Double(); tree.moveTo(x, y); tree.lineTo(x + 18, y - h); tree.lineTo(x + 36, y); tree.closePath(); g.fill(tree);
        }
        g.dispose(); return image;
    }
    private static void mountain(Graphics2D g, int color, int[] xs, int[] ys) {
        Path2D path = new Path2D.Double(); path.moveTo(-10, 810); path.lineTo(-10, ys[0]);
        for (int i = 0; i < xs.length; i++) path.lineTo(xs[i], ys[i]);
        path.lineTo(1290, 810); path.closePath(); g.setColor(new Color(color)); g.fill(path);
    }
}
