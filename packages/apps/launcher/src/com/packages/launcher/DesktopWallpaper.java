package com.packages.launcher;

import com.android.os.Handler;
import com.android.wallpaper.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Single worker and UI-owned buffer exchange: never mutate the image being displayed. */
final class DesktopWallpaper {
    private final LauncherSurface surface;
    private final WallpaperStore store = WallpaperStore.userStore();
    private final Consumer<String> warning;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "launcher-wallpaper"); worker.setDaemon(true); return worker;
    });
    private boolean closed, paused, inFlight, refresh = true;
    private BufferedImage displayed, spare;
    private long epoch = System.nanoTime(), pausedAt;
    private final Handler ui = new Handler(message -> { if (!closed) ((Runnable) message.obj).run(); return true; });
    // Worker-owned state. Profile I/O runs once a second, not once per animation frame.
    private String revision;
    private WallpaperStore.Selection selection;
    private long nextProfileCheck;
    private int previousWidth, previousHeight;
    private AnimatedWallpaper animation;
    DesktopWallpaper(LauncherSurface surface, Consumer<String> warning) {
        this.surface = surface; this.warning = warning; schedule(0);
    }
    private void schedule(long delay) {
        if (!closed && !paused) { ui.removeMessages(0); ui.sendMessageDelayed(ui.obtainMessage(0, (Runnable) this::check), delay); }
    }
    void setPaused(boolean value) {
        if (closed || paused == value) return;
        paused = value;
        if (paused) { pausedAt = System.nanoTime(); ui.removeMessages(0); }
        else { epoch += System.nanoTime()-pausedAt; refresh = true; if (!inFlight) schedule(0); }
    }
    private void check() {
        if (closed || paused || inFlight) return;
        final int width = surface.getWidth(), height = surface.getHeight();
        if (width < 1 || height < 1) { schedule(100); return; }
        inFlight = true;
        final boolean force = refresh; refresh = false;
        final long begin = System.nanoTime();
        final double seconds = (begin-epoch)/1e9;
        final BufferedImage reusable = spare; spare = null;
        io.execute(() -> {
            BufferedImage rendered = null;
            String failure = null;
            boolean changed = false;
            if (selection == null || begin >= nextProfileCheck) {
                nextProfileCheck = begin + 1000000000L;
                String current;
                try { current = store.revision(); }
                catch (Exception error) { current = "unavailable:" + error.getMessage(); }
                if (selection == null || !current.equals(revision)) {
                    try { selection = store.load(); }
                    catch (Exception error) { selection = WallpaperStore.builtin("mountain"); failure = "壁纸加载失败，已恢复默认背景：" + error.getMessage(); }
                    revision = current; changed = true; animation = null;
                }
            }
            boolean live = AnimatedWallpaper.supports(selection.builtin);
            if (live || force || changed || width != previousWidth || height != previousHeight) {
                double limit = Math.min(1, Math.sqrt((live ? 1024000.0 : 16777216.0) / ((double)width*height)));
                int w = Math.max(1,(int)(width*limit)), h = Math.max(1,(int)(height*limit));
                try {
                    if (live) {
                        if (animation == null || width != previousWidth || height != previousHeight)
                            animation = new AnimatedWallpaper(selection.builtin,w,h);
                        rendered = reusable != null && reusable.getWidth()==w && reusable.getHeight()==h
                                ? reusable : new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                        animation.render(rendered,seconds);
                    } else rendered = store.render(selection,w,h);
                } catch (Exception error) {
                    rendered = WallpaperRenderer.builtin("mountain",w,h);
                    failure = "壁纸加载失败，已恢复默认背景：" + error.getMessage();
                    // A failed imported image should not trigger decoding on every frame.
                    selection = WallpaperStore.builtin("mountain"); live = false; animation = null;
                }
                previousWidth = width; previousHeight = height;
            }
            final BufferedImage image = rendered;
            final String message = failure;
            final boolean animated = live;
            ui.sendMessage(ui.obtainMessage(1, (Runnable) () -> {
                inFlight = false;
                if (!paused && surface.getWidth()==width && surface.getHeight()==height && image != null) {
                    spare = displayed; displayed = image; surface.setWallpaper(image);
                    if (message != null) warning.accept(message);
                } else { spare = image == null ? reusable : image; if (image != null) refresh = true; }
                long spent = (System.nanoTime()-begin)/1000000L;
                schedule(animated ? Math.max(0,50-spent) : 1000);
            }));
        });
    }
    void close() { closed = true; ui.removeMessages(0); ui.removeMessages(1); io.shutdownNow(); displayed = spare = null; }
}
