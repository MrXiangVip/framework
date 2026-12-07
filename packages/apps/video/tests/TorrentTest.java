package com.packages.video;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.libtorrent4j.*;
import org.libtorrent4j.swig.error_code;

public final class TorrentTest {
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    interface Condition { boolean ready(); }
    static void await(Condition condition, String message) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
        while (!condition.ready()) { if (System.nanoTime() > end) throw new AssertionError(message); Thread.sleep(30); }
    }
    static HttpURLConnection connection(String url, String method, String range) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(2000); c.setReadTimeout(50000); c.setRequestMethod(method);
        if (range != null) c.setRequestProperty("Range", range); return c;
    }
    static byte[] body(HttpURLConnection c) throws Exception {
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096]; int n; while ((n = in.read(b)) >= 0) out.write(b, 0, n);
            if (c.getContentLengthLong() >= 0 && out.size() != c.getContentLengthLong()) throw new EOFException("HTTP body interrupted");
            return out.toByteArray();
        } finally { c.disconnect(); }
    }
    static void ranges() throws Exception {
        byte[] data = new byte[1000]; new Random(7).nextBytes(data);
        try (TorrentStreamServer server = new TorrentStreamServer(new TorrentStreamServer.Source() {
            public long length() { return data.length; }
            public int read(long offset, byte[] bytes, int count) { int n = Math.min(count, data.length - (int) offset); System.arraycopy(data, (int) offset, bytes, 0, n); return n; }
        })) {
            String url = server.url();
            HttpURLConnection c = connection(url, "GET", "bytes=5-19"); check(c.getResponseCode() == 206, "206"); check("bytes 5-19/1000".equals(c.getHeaderField("Content-Range")), "Content-Range"); check(Arrays.equals(body(c), Arrays.copyOfRange(data, 5, 20)), "range bytes");
            check(Arrays.equals(body(connection(url, "GET", "bytes=-15")), Arrays.copyOfRange(data, 985, 1000)), "suffix range");
            check(Arrays.equals(body(connection(url, "GET", "bytes=985-")), Arrays.copyOfRange(data, 985, 1000)), "open range");
            check(Arrays.equals(body(connection(url, "GET", null)), data), "full response");
            for (String invalid : new String[]{"bytes=1000-", "bytes=20-10", "bytes=0-1,4-5", "bytes=-0", "bytes=99999999999999999999999-"}) {
                c = connection(url, "GET", invalid); check(c.getResponseCode() == 416, "invalid range " + invalid); c.disconnect();
            }
            c = connection(url, "HEAD", null); check(c.getResponseCode() == 200 && c.getContentLengthLong() == 1000 && c.getInputStream().read() == -1, "HEAD"); c.disconnect();
            c = connection(url, "POST", null); check(c.getResponseCode() == 405, "405"); c.disconnect();
            c = connection(url + "/other", "GET", null); check(c.getResponseCode() == 404, "capability path"); c.disconnect();
        }
        System.out.println("PASS: HTTP full/head/suffix/open/range, invalid ranges and capability path");
    }
    static SessionManager seeder(Path metadata, Path directory) throws Exception {
        SessionManager session = new SessionManager(); SessionParams params = new SessionParams(TorrentManager.settings(true)); params.setPosixDiskIO(); session.start(params);
        AddTorrentParams add = new AddTorrentParams(); add.setTorrentInfo(new TorrentInfo(metadata.toFile())); add.setSavePath(directory.toString());
        add.setFlags(add.getFlags().and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv()));
        error_code error = new error_code(); TorrentHandle h = new TorrentHandle(session.swig().add_torrent(add.swig(), error)); check(error.value() == 0, error.message());
        await(() -> h.status().isSeeding(), "seeder checking"); await(() -> session.swig().listen_port() > 0, "seeder listen"); return session;
    }
    static void transfer(Path fixture, Path workspace) throws Exception {
        TorrentRuntime.load(); Path metadata = fixture.resolve("sample.torrent");
        SessionManager seed = seeder(metadata, fixture);
        VideoEngine engine = new VideoEngine(); ExecutorService requests = Executors.newSingleThreadExecutor();
        TorrentManager manager = new TorrentManager(workspace.resolve("tasks"), true);
        String url = null;
        try {
            List<TorrentManager.Entry> entries = manager.load(metadata);
            check(entries.size() == 2 && entries.get(0).offset > 0, "multi-file videos exclude text and account for file offset");
            TorrentManager.Entry entry = entries.get(0);
            url = manager.start(entry); manager.limitDownload(128 * 1024); manager.connectPeer(seed.swig().listen_port());
            VideoEngine.Media media = VideoEngine.probeStream(entry.path, url, manager::isBuffering);
            engine.setRenderSize(640, 360); engine.open(media);
            await(() -> engine.getFrame() != null || engine.getState().equals("Error"), "first streamed frame");
            check(engine.getFrame() != null, engine.getError());
            check(manager.handle().fileProgress()[entry.index] < entry.size, "must decode before the selected file completes");
            System.out.println("PASS: actual loopback P2P, verified multi-file offset, FFprobe and video frame before download completion: " + manager.status());
            engine.togglePause(); engine.seek(25);
            await(() -> engine.getFrame() != null && engine.getPosition() >= 25, "seek priority");
            check(engine.getState().equals("Paused"), "paused seek stream"); engine.close();
            long offset = entry.size / 2; int piece = (int) ((entry.offset + offset) / new TorrentInfo(metadata.toFile()).pieceLength());
            while (manager.handle().havePiece(piece) && offset < entry.size - 131072) { offset += 65536; piece = (int) ((entry.offset + offset) / new TorrentInfo(metadata.toFile()).pieceLength()); }
            check(!manager.handle().havePiece(piece), "fixture still has missing blocks");
            manager.togglePause(); check(manager.isPaused(), "download pause");
            final String stream = url; final long target = offset;
            Future<byte[]> read = requests.submit(() -> body(connection(stream, "GET", "bytes=" + target + "-" + (target + 4095))));
            Thread.sleep(350); check(!read.isDone(), "missing pieces must block, not return sparse zeroes"); manager.togglePause();
            manager.connectPeer(seed.swig().listen_port()); byte[] actual = read.get(40, TimeUnit.SECONDS), expected = new byte[4096];
            try (RandomAccessFile file = new RandomAccessFile(fixture.resolve("bundle/sample.mp4").toFile(), "r")) { file.seek(target); file.readFully(expected); }
            check(Arrays.equals(actual, expected), "verified bytes after resume");
            long before = manager.handle().fileProgress()[entry.index]; manager.stop();
            try { connection(url, "GET", null).getResponseCode(); throw new AssertionError("HTTP listener leaked"); } catch (IOException expectedClose) { }
            entries = manager.load(metadata); url = manager.start(entries.get(0));
            final TorrentManager.Entry reopened = entries.get(0);
            await(() -> manager.handle().fileProgress()[reopened.index] >= before, "reimport must recheck and retain downloaded pieces");
            long missing = -1; TorrentInfo reopenedInfo = new TorrentInfo(metadata.toFile());
            for (long n = 0; n < reopened.size - 4096; n += reopenedInfo.pieceLength()) {
                if (!manager.handle().havePiece((int) ((reopened.offset + n) / reopenedInfo.pieceLength()))) { missing = n; break; }
            }
            check(missing >= 0, "missing block for cancellation"); final long absent = missing; final String reopenedUrl = url;
            Future<byte[]> pending = requests.submit(() -> body(connection(reopenedUrl, "GET", "bytes=" + absent + "-" + (absent + 4095))));
            await(manager::isBuffering, "pending range waits"); manager.stop();
            try { pending.get(3, TimeUnit.SECONDS); throw new AssertionError("cancel returned unavailable bytes"); } catch (ExecutionException expectedCancel) { }
            check(Files.exists(entry.path), "cancel keeps data");
            check(new TorrentManager(workspace.resolve("tasks"), true).restore().size() == 2, "last task metadata persists");
            Path symbolic = workspace.resolve("symbolic-tasks"); Files.createSymbolicLink(symbolic, fixture);
            try { new TorrentManager(symbolic, true).load(metadata); throw new AssertionError("symlink destination accepted"); } catch (IOException expectedUnsafe) { }
            System.out.println("PASS: seek deadlines, pause/missing block wait/resume, byte equality, cancel/port cleanup and disk recheck resume, pending request cancellation and unsafe destination rejection");
        } finally { engine.close(); manager.close(); requests.shutdownNow(); seed.stop(); }
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("framework.video.disableAudio", "true");
        ranges(); transfer(Paths.get(args[0]), Paths.get(args[1]));
    }
}
