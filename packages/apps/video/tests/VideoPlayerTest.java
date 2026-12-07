package com.packages.video;

import com.android.os.*;
import com.android.view.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

public final class VideoPlayerTest {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    interface Condition { boolean ready(); }
    static void await(Condition condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.ready()) { if (System.nanoTime() > deadline) throw new AssertionError("Decoder timeout"); Thread.sleep(25); }
    }
    static void engine(Path file) throws Exception {
        VideoEngine.Media media = VideoEngine.probe(file);
        check(media.width == 1280 && Math.abs(media.fps - 30) < .01, "Source dimensions and frame rate");
        VideoEngine engine = new VideoEngine(); engine.setRenderSize(960, 540); engine.open(media);
        await(() -> engine.getFrame() != null);
        check(engine.getFrame().getWidth() == 960 && engine.getFrame().getHeight() == 540, "Adaptive decoding exceeds old 360p output");
        engine.togglePause(); engine.seek(7);
        await(() -> engine.getFrame() != null && engine.getPosition() >= 7);
        check(engine.getState().equals("Paused"), "Seek preserves pause");
        engine.setRenderSize(1280, 720); Thread.sleep(800); engine.updateRenderSize();
        await(() -> engine.getFrame().getWidth() == 1280);
        check(engine.getState().equals("Paused"), "Resize preserves position and pause");
        engine.close();
        await(() -> Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.isAlive() && t.getName().equals("video-decoder")));
        PlaybackHistory history = new PlaybackHistory(); history.save(media, 7, 40);
        check(new PlaybackHistory().position(media) == 7 && new PlaybackHistory().volume() == 40, "Persistent position and volume");
        history.save(media, media.duration, 40);
        check(new PlaybackHistory().position(media) == 0, "Finished videos start over");
        history.save(media, 7, 40);
        System.out.println("PASS: FFmpeg adaptive decode, source fps, paused seek/resize, persistent resume and completed-video reset");
    }
    static VideoView view;
    static ViewRootImpl window;
    static WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(900, 650);
    static Handler handler;
    static int stage;
    static long deadline, hiddenSince;
    static String driver;
    static void image(String name) throws Exception {
        ImageIO.write(ViewRootImpl.renderToImage(view, view.getWidth(), view.getHeight()), "png",
                Paths.get("out/video-tests/" + name + ".png").toFile());
    }
    static void click(String id) throws Exception {
        View button = view.findViewById(id);
        int x = button.getLeft() + button.getWidth() / 2, y = button.getTop() + button.getHeight() / 2;
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        check(new ProcessBuilder(driver, pid, "1", "" + x, "" + y, "0").start().waitFor() == 0, "Native click");
    }
    static void tick() throws Exception {
        if (System.nanoTime() > deadline) throw new AssertionError("UI timeout at stage " + stage);
        if (stage == 0 && view.isViewing() && view.getEngine().getFrame() != null) {
            check(view.getEngine().getState().equals("Paused") && view.getEngine().getPosition() >= 7, "Resume asks before playing");
            image("windowed"); click("play"); stage++;
        } else if (stage == 1 && view.getEngine().getState().equals("Playing")) { click("fullscreen"); stage++; }
        else if (stage == 2 && view.getWidth() == 1280) { image("fullscreen-controls"); hiddenSince = System.nanoTime(); stage++; }
        else if (stage == 3 && !view.areControlsVisible()) {
            check(System.nanoTime() - hiddenSince >= TimeUnit.SECONDS.toNanos(2), "Controls hide after inactivity");
            image("fullscreen-video"); click("picture"); stage++;
        } else if (stage == 4 && view.areControlsVisible()) { click("fullscreen"); stage++; }
        else if (stage == 5 && !view.isFullscreen() && view.getWidth() == 900) {
            view.closePlayer(); view.closePlayer(); window.close();
            System.out.println("PASS: native window, resume choice, fullscreen request/restore, automatic controls and idempotent cleanup");
            System.exit(0);
        }
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("framework.video.history", args[1]); System.setProperty("framework.video.disableAudio", "true");
        engine(Paths.get(args[0]));
        if (args.length == 2) return;
        Files.createDirectories(Paths.get("out/video-tests")); Looper.prepareMainLooper();
        System.setProperty("framework.video.file", args[0]);
        driver = args[2]; view = new VideoView(null, null); window = new ViewRootImpl(null, 0);
        view.setFullscreenListener(value -> { attrs.fullscreen = value; window.setLayoutParams(attrs); });
        window.setView(view, attrs, null, 0); deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        handler = new Handler(message -> {
            try { tick(); handler.sendMessageDelayed(handler.obtainMessage(1, null), 100); }
            catch (Throwable error) { error.printStackTrace(); view.closePlayer(); window.close(); System.exit(1); }
            return true;
        });
        handler.sendMessageDelayed(handler.obtainMessage(1, null), 100); Looper.loop();
    }
}
