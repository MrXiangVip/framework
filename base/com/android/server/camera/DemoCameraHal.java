package com.android.server.camera;

import java.awt.*;
import java.awt.image.BufferedImage;

/** Explicit test/demo backend; never substituted silently for a real camera. */
final class DemoCameraHal implements CameraHal {
    private int index;
    public BufferedImage nextFrame() {
        BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setPaint(new GradientPaint(0, 0, new Color(0x294b72), 640, 480, new Color(0x65c3b5)));
            g.fillRect(0, 0, 640, 480);
            g.setColor(Color.YELLOW); g.fillOval(60 + (index++ * 5) % 420, 100, 80, 80);
            g.setColor(Color.WHITE); g.drawString("DEMO - NOT A CAMERA", 40, 55);
        } finally { g.dispose(); }
        return image;
    }
    public void close() { }
}
