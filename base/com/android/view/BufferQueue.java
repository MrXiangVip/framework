package com.android.view;

import java.awt.image.BufferedImage;

/**
 * Small producer/consumer queue for software frames.  It mirrors Android's
 * BufferQueue ownership states while keeping the X11 backend synchronous.
 */
final class BufferQueue {
    private BufferedImage[] buffers = new BufferedImage[2];
    private boolean[] drawing = new boolean[2];
    private int width, height;

    synchronized BufferedImage acquire(int w, int h) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Invalid buffer size");
        if (w != width || h != height) {
            width = w; height = h;
            buffers = new BufferedImage[] {newImage(w, h), newImage(w, h)};
            drawing = new boolean[2];
        }
        for (int i = 0; i < buffers.length; i++) {
            if (!drawing[i]) { drawing[i] = true; return buffers[i]; }
        }
        // The X11 backend presents synchronously, so this is only a defensive
        // fallback if a future asynchronous consumer holds both buffers.
        drawing[0] = true;
        return buffers[0];
    }

    synchronized void release(BufferedImage buffer) {
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] == buffer) { drawing[i] = false; return; }
        }
        throw new IllegalArgumentException("Buffer does not belong to this queue");
    }

    synchronized void resize(int w, int h) {
        if (w != width || h != height) {
            width = 0; height = 0;
            buffers = new BufferedImage[2]; drawing = new boolean[2];
        }
    }

    private static BufferedImage newImage(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }
}
