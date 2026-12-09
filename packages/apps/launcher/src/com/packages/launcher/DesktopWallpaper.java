package com.packages.launcher;

import com.android.os.Handler;
import com.android.wallpaper.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Independent worker: image reads/scaling never block AMS requests or UI drawing. */
final class DesktopWallpaper {
    private final LauncherSurface surface;
    private final WallpaperStore store = WallpaperStore.userStore();
    private final Consumer<String> warning;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "launcher-wallpaper"); worker.setDaemon(true); return worker;
    });
    private boolean closed;
    private final Handler ui = new Handler(message -> { if (!closed) ((Runnable) message.obj).run(); return true; });
    // Accessed only on the worker; the next check is scheduled after the previous finishes.
    private String previousRevision;
    private int previousWidth, previousHeight;
    DesktopWallpaper(LauncherSurface surface, Consumer<String> warning) {
        this.surface = surface; this.warning = warning; schedule(0);
    }
    private void schedule(long delay) { if (!closed) ui.sendMessageDelayed(ui.obtainMessage(0, (Runnable) this::check), delay); }
    private void check() {
        final int width = surface.getWidth(), height = surface.getHeight();
        if (width < 1 || height < 1) { schedule(100); return; }
        io.execute(() -> {
            String revision;
            try { revision = store.revision(); }
            catch (Exception error) { revision = "unavailable:" + error.getMessage(); }
            BufferedImage rendered = null;
            String errorMessage = null;
            if (!revision.equals(previousRevision) || width != previousWidth || height != previousHeight) {
                double limit = Math.min(1, Math.sqrt(16777216.0 / ((double) width * height)));
                int w = Math.max(1, (int) (width * limit)), h = Math.max(1, (int) (height * limit));
                try { rendered = store.render(store.load(), w, h); }
                catch (Exception error) {
                    rendered = WallpaperRenderer.builtin("mountain", w, h);
                    errorMessage = "壁纸加载失败，已恢复默认背景：" + error.getMessage();
                }
                previousRevision = revision; previousWidth = width; previousHeight = height;
            }
            final BufferedImage image = rendered;
            final String failure = errorMessage;
            ui.sendMessage(ui.obtainMessage(0, (Runnable) () -> {
                // A resize during decode is handled by the next check, without publishing stale geometry.
                if (surface.getWidth() == width && surface.getHeight() == height && image != null) {
                    surface.setWallpaper(image);
                    if (failure != null) warning.accept(failure);
                }
                schedule(1000);
            }));
        });
    }
    void close() { closed = true; ui.removeMessages(0); io.shutdownNow(); }
}
