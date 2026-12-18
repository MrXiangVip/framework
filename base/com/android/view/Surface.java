package com.android.view;

import com.android.wm.XWindow;
import java.awt.image.BufferedImage;

/**
 * Framework drawing target.  The first implementation uses a software
 * BufferQueue and an X11 consumer; a native/shared-buffer consumer can replace
 * this class without changing ViewRootImpl or applications.
 */
public final class Surface implements AutoCloseable {
    private final XWindow window;
    private final BufferQueue queue = new BufferQueue();
    private boolean closed;

    public Surface(XWindow window, int width, int height) {
        if (window == null) throw new NullPointerException("window");
        this.window = window;
        queue.resize(width, height);
    }

    public synchronized BufferedImage lockCanvas(int width, int height) {
        if (closed) throw new IllegalStateException("Surface is closed");
        return queue.acquire(width, height);
    }

    public synchronized void unlockCanvasAndPost(BufferedImage canvas) {
        if (closed) { queue.release(canvas); return; }
        try { window.present(canvas); }
        finally { queue.release(canvas); }
    }

    public synchronized void resize(int width, int height) {
        if (closed) return;
        queue.resize(width, height);
    }

    public synchronized boolean isValid() { return !closed && !window.isClosed(); }

    @Override public synchronized void close() { closed = true; }
}
