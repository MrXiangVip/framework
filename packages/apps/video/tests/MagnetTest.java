package com.packages.video;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.libtorrent4j.*;

/** Actual BEP 9 metadata exchange against a loopback seeder, no public discovery. */
public final class MagnetTest {
    static String link(Path fixture, int port) {
        return "magnet:?xt=urn:btih:" + new TorrentInfo(fixture.resolve("sample.torrent").toFile()).infoHash()
                + "&dn=Sample%20video&x.pe=127.0.0.1%3A" + port;
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("framework.video.disableAudio", "true"); TorrentRuntime.load();
        Path fixture = Paths.get(args[0]), root = Paths.get(args[1]);
        SessionManager seed = TorrentTest.seeder(fixture.resolve("sample.torrent"), fixture);
        TorrentManager manager = new TorrentManager(root, true); ExecutorService worker = Executors.newSingleThreadExecutor(); VideoEngine engine = new VideoEngine();
        try {
            for (String invalid : new String[]{"magnet:?dn=no-hash", "magnet:?xt=urn:btih:bad", "http://example.com", "magnet:?xt=urn:btmh:1220" + String.join("", Collections.nCopies(64, "0"))}) {
                try { manager.loadMagnet(invalid, 500); throw new AssertionError("Accepted invalid/unsupported magnet"); } catch (IOException expected) { }
            }
            String missing = "magnet:?xt=urn:btih:0000000000000000000000000000000000000001";
            try { manager.loadMagnet(missing, 200); throw new AssertionError("Expected metadata timeout"); }
            catch (IOException expected) { TorrentTest.check(expected.getMessage().contains("timed out"), "clear metadata timeout"); }
            TorrentTest.check(manager.handle() == null && !manager.isFetchingMetadata(), "timeout cleanup");
            Future<?> waiting = worker.submit(() -> { try { manager.loadMagnet(missing); throw new AssertionError("Expected cancellation"); } catch (IOException expected) { } });
            TorrentTest.await(manager::isFetchingMetadata, "metadata acquisition started"); manager.stop(); waiting.get(3, TimeUnit.SECONDS);
            TorrentTest.check(manager.handle() == null, "cancel closes metadata task");
            Future<List<TorrentManager.Entry>> exchange = worker.submit(() -> manager.loadMagnet(link(fixture, seed.swig().listen_port()), 15000));
            for (int n = 0; n < 15 && !exchange.isDone(); n++) {
                Thread.sleep(1000); TorrentHandle diagnostic = manager.handle();
                if (diagnostic != null) System.out.println("Metadata test: peers=" + diagnostic.status().numPeers() + " state=" + diagnostic.status().state() + " paused=" + diagnostic.getFlags().and_(TorrentFlags.PAUSED).non_zero() + " hash=" + diagnostic.infoHash());
            }
            List<TorrentManager.Entry> videos = exchange.get();
            TorrentTest.check(videos.size() == 2 && !Files.exists(videos.get(0).path), "metadata only, no payload before selection");
            TorrentTest.check(manager.handle() == null && !manager.isFetchingMetadata(), "metadata session released");
            TorrentTest.check(new TorrentManager(root, true).restore().size() == 2, "magnet metadata persists as usable torrent");
            try (java.util.stream.Stream<Path> children = Files.list(root)) { TorrentTest.check(children.noneMatch(p -> p.getFileName().toString().startsWith(".metadata-")), "temporary metadata directories cleaned"); }
            String url = manager.start(videos.get(0)); manager.limitDownload(128 * 1024);
            VideoEngine.Media media = VideoEngine.probeStream(videos.get(0).path, url, manager::isBuffering); engine.open(media);
            TorrentTest.await(() -> engine.getFrame() != null || engine.getState().equals("Error"), "magnet video frame");
            TorrentTest.check(engine.getFrame() != null, engine.getError());
            TorrentTest.check(manager.handle().fileProgress()[videos.get(0).index] < videos.get(0).size, "magnet streams before complete");
            System.out.println("PASS: magnet validation, timeout/cancel cleanup, real metadata-only exchange, persisted file list and streaming before completion");
        } finally { engine.close(); manager.close(); seed.stop(); worker.shutdownNow(); }
    }
}
