package com.packages.video;

import com.android.os.*;
import com.android.view.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.libtorrent4j.SessionManager;

/** Real X11 input into the import/file picker, streamed playback and task controls. */
public final class TorrentUiTest {
    static VideoView view; static ViewRootImpl window; static Handler handler;
    static SessionManager seed; static TorrentManager task; static String driver;
    static boolean magnet; static String magnetLink;
    static int stage; static boolean connected; static long deadline;
    static void image(String name) throws Exception { ImageIO.write(ViewRootImpl.renderToImage(view, view.getWidth(), view.getHeight()), "png", Paths.get("out/video-tests/" + (magnet ? "magnet-" : "") + name + ".png").toFile()); }
    static void click(String id) throws Exception {
        View button = view.findViewById(id);
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        TorrentTest.check(button.getWidth() > 0, "Control visible: " + id);
        TorrentTest.check(new ProcessBuilder(driver, pid, "1", "" + (button.getLeft() + button.getWidth()/2), "" + (button.getTop() + button.getHeight()/2), "0").start().waitFor() == 0, "Native click");
    }
    static void finish(int code) { view.closePlayer(); window.close(); seed.stop(); System.exit(code); }
    static void tick() throws Exception {
        if (System.nanoTime() > deadline) throw new AssertionError("Torrent UI timeout at " + stage + ": " + view.getStatus() + " / " + view.getEngine().getError());
        if (stage == -2 && view.isBusy() && task.isFetchingMetadata()) { image("metadata-wait"); click("cancel"); stage++; }
        else if (stage == -1 && !view.isBusy()) {
            ((com.android.widget.EditText) view.findViewById("path")).setText(magnetLink); click("open"); stage++;
        }
        else if (stage == 0 && !view.isBusy() && view.getFileCount() == 2) { image("torrent-files"); click("row_0"); stage++; }
        else if (stage == 1) {
            if (!connected && task.handle() != null) { task.limitDownload(128 * 1024); task.connectPeer(seed.swig().listen_port()); connected = true; }
            if (view.isViewing() && view.getEngine().getFrame() != null) { image("torrent-playing"); click("torrent"); stage++; }
        } else if (stage == 2 && !view.isBusy() && !view.isViewing()) { click("download_pause"); stage++; }
        else if (stage == 3 && task.isPaused()) { image("torrent-paused"); click("download_pause"); stage++; }
        else if (stage == 4 && !task.isPaused()) { click("cancel"); stage++; }
        else if (stage == 5 && task.handle() == null) {
            image("torrent-cancelled"); click("row_1"); stage++;
        } else if (stage == 6 && view.isBusy() && task.handle() != null) { click("cancel"); stage++; }
        else if (stage == 7 && !view.isBusy() && task.handle() == null) {
            System.out.println("PASS: real X11 torrent import, file selection, streaming frame, download pause/resume/cancel, cancellation during probe and close"); finish(0);
        }
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("framework.video.disableAudio", "true");
        System.setProperty("framework.video.torrent.localOnly", "true");
        System.setProperty("framework.video.file", Paths.get(args[0]).resolve("sample.torrent").toString());
        System.setProperty("framework.video.torrent.directory", args[1]);
        System.setProperty("framework.video.history", args[1] + "/history.properties");
        TorrentRuntime.load(); seed = TorrentTest.seeder(Paths.get(args[0]).resolve("sample.torrent"), Paths.get(args[0]));
        magnet = args.length > 3; magnetLink = MagnetTest.link(Paths.get(args[0]), seed.swig().listen_port());
        if (magnet) { stage = -2; System.setProperty("framework.video.file", "magnet:?xt=urn:btih:0000000000000000000000000000000000000001"); }
        Looper.prepareMainLooper(); driver = args[2]; view = new VideoView(null, null);
        java.lang.reflect.Field field = VideoView.class.getDeclaredField("torrents"); field.setAccessible(true); task = (TorrentManager) field.get(view);
        window = new ViewRootImpl(null, 0); window.setView(view, new WindowManager.LayoutParams(1000, 720), null, 0);
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        handler = new Handler(message -> {
            try { tick(); handler.sendMessageDelayed(handler.obtainMessage(1, null), 100); }
            catch (Throwable error) { error.printStackTrace(); finish(1); }
            return true;
        });
        handler.sendMessageDelayed(handler.obtainMessage(1, null), 100); Looper.loop();
    }
}
