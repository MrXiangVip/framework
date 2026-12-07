package com.packages.video;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.libtorrent4j.*;
import org.libtorrent4j.swig.error_code;

/** One active torrent per player. Disk contents are rechecked when a task is reopened. */
final class TorrentManager implements AutoCloseable {
    static final class Entry {
        final int index; final Path path; final long size, offset;
        Entry(int index, Path path, long size, long offset) { this.index = index; this.path = path; this.size = size; this.offset = offset; }
    }
    private final Path root;
    private final boolean localOnly;
    private SessionManager session;
    private TorrentInfo info;
    private volatile TorrentHandle handle;
    private volatile TorrentStreamServer server;
    private volatile boolean cancelled = true, paused;
    private volatile Entry selected;
    private final AtomicInteger waiting = new AtomicInteger();
    private final Map<Integer, Integer> deadlines = new HashMap<>();
    private List<Entry> entries = Collections.emptyList();
    private Path folder, metadataDirectory;
    private volatile boolean fetchingMetadata;
    private List<TcpEndpoint> magnetPeers = Collections.emptyList();
    TorrentManager() { this(Paths.get(System.getProperty("framework.video.torrent.directory", Paths.get(System.getProperty("user.home"), ".framework", "torrents").toString())), Boolean.getBoolean("framework.video.torrent.localOnly")); }
    TorrentManager(Path root, boolean localOnly) { this.root = root.toAbsolutePath().normalize(); this.localOnly = localOnly; }
    synchronized List<Entry> load(Path torrent) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Torrent import cancelled");
        stop(); TorrentRuntime.load();
        if (!Files.isRegularFile(torrent) || Files.size(torrent) > 16 * 1024 * 1024) throw new IOException("Choose a .torrent file smaller than 16 MiB");
        byte[] metadata = Files.readAllBytes(torrent);
        magnetPeers = Collections.emptyList();
        return acceptMetadata(metadata);
    }
    private List<Entry> acceptMetadata(byte[] metadata) throws IOException {
        if (metadata.length > 16 * 1024 * 1024) throw new IOException("Torrent metadata exceeds 16 MiB");
        TorrentInfo next;
        try { next = new TorrentInfo(metadata); } catch (RuntimeException e) { throw new IOException("Invalid torrent metadata", e); }
        if (!next.isValid() || !next.hasV1() || next.numFiles() > 2048 || next.pieceLength() > 4 * 1024 * 1024) throw new IOException("Unsupported torrent (requires v1/hybrid, <=2048 files, <=4 MiB pieces)");
        Path destination = root.resolve(next.infoHash().toString()).resolve("content");
        safeDirectories(destination);
        List<Entry> videos = new ArrayList<>(); Set<Path> paths = new HashSet<>();
        FileStorage storage = next.files();
        for (int i = 0; i < storage.numFiles(); i++) {
            String name = storage.filePath(i);
            Path relative = Paths.get(name), target = destination.resolve(relative).normalize();
            if (relative.isAbsolute() || name.indexOf('\\') >= 0 || !target.startsWith(destination) || relative.toString().contains("..")
                    || storage.fileFlags(i).and_(FileStorage.FLAG_SYMLINK).non_zero() || !paths.add(target)) throw new IOException("Unsafe torrent file path");
            safeDirectories(target.getParent());
            if (Files.isSymbolicLink(target)) throw new IOException("Torrent destination is a symbolic link");
            if (!storage.padFileAt(i) && storage.fileSize(i) > 0 && isVideo(name)) videos.add(new Entry(i, target, storage.fileSize(i), storage.fileOffset(i)));
        }
        if (videos.isEmpty()) throw new IOException("No video files in this torrent");
        info = next; folder = destination.getParent(); entries = Collections.unmodifiableList(videos); selected = null;
        atomicWrite(folder.resolve("source.torrent"), metadata);
        atomicWrite(root.resolve("last"), next.infoHash().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return entries;
    }
    List<Entry> loadMagnet(String link) throws IOException { return loadMagnet(link, 120000); }
    List<Entry> loadMagnet(String link, long timeoutMillis) throws IOException {
        final TorrentHandle metadataHandle;
        final List<TcpEndpoint> peers;
        final String uri;
        synchronized (this) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Magnet import cancelled");
            if (link == null || link.length() > 4096 || !link.regionMatches(true, 0, "magnet:?", 0, 8)) throw new IOException("Invalid magnet link");
            // This binding parses x.pe before URL-decoding its endpoint separators.
            String[] queryParts = link.substring(8).split("&", -1);
            for (int i = 0; i < queryParts.length; i++) if (queryParts[i].startsWith("x.pe="))
                queryParts[i] = queryParts[i].replaceAll("(?i)%3a", ":").replaceAll("(?i)%5b", "[").replaceAll("(?i)%5d", "]");
            uri = "magnet:?" + String.join("&", queryParts);
            TorrentRuntime.load();
            AddTorrentParams add;
            try { add = AddTorrentParams.parseMagnetUri(uri); }
            catch (RuntimeException e) { throw new IOException("Invalid magnet link: " + e.getMessage(), e); }
            if (!add.getInfoHashes().hasV1()) throw new IOException("Magnet link requires a v1 btih hash (v2-only is not supported)");
            peers = add.peers();
            stop(); entries = Collections.emptyList(); selected = null; info = null; magnetPeers = Collections.emptyList();
            try {
                safeDirectories(root); metadataDirectory = Files.createTempDirectory(root, ".metadata-");
                session = new SessionManager(); SessionParams parameters = new SessionParams(settings(localOnly)); parameters.setPosixDiskIO(); session.start(parameters);
                add.setSavePath(metadataDirectory.toString());
                // Fetch metadata only. Do not download payload before validation and user selection.
                add.setFlags(add.getFlags().and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv())
                        .or_(TorrentFlags.UPLOAD_MODE));
                error_code error = new error_code(); handle = new TorrentHandle(session.swig().add_torrent(add.swig(), error));
                if (error.value() != 0) throw new IOException(error.message());
                handle.resume();
                for (TcpEndpoint peer : peers) handle.swig().connect_peer(peer.swig());
                metadataHandle = handle; cancelled = false; fetchingMetadata = true;
            } catch (Exception e) { stop(); throw new IOException("Cannot fetch magnet metadata: " + e.getMessage(), e); }
        }
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        try {
            while (true) {
                synchronized (this) {
                    if (Thread.currentThread().isInterrupted() || handle != metadataHandle || cancelled) throw new InterruptedIOException("Magnet import cancelled");
                    TorrentStatus current = metadataHandle.status();
                    if (current.errorCode().isError()) throw new IOException("Magnet metadata error: " + current.errorCode().getMessage());
                    if (current.hasMetadata()) {
                        AddTorrentParams result = AddTorrentParams.parseMagnetUri(uri);
                        result.setTorrentInfo(metadataHandle.torrentFile());
                        byte[] metadata = Vectors.byte_vector2bytes(org.libtorrent4j.swig.libtorrent.write_torrent_file_buf_ex(result.swig()));
                        stop();
                        List<Entry> loaded = acceptMetadata(metadata); magnetPeers = peers;
                        return loaded;
                    }
                }
                if (System.nanoTime() >= end) throw new IOException("Magnet metadata timed out; check available peers, the link and network, then retry.");
                try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new InterruptedIOException("Magnet import cancelled"); }
            }
        } finally { synchronized (this) { if (handle == metadataHandle) stop(); } }
    }
    boolean isFetchingMetadata() { return fetchingMetadata; }
    synchronized List<Entry> restore() throws IOException {
        if (!entries.isEmpty()) return entries;
        String hash = new String(Files.readAllBytes(root.resolve("last")), java.nio.charset.StandardCharsets.UTF_8).trim();
        if (!hash.matches("[0-9a-fA-F]{40}")) throw new IOException("Invalid saved torrent");
        return load(root.resolve(hash).resolve("source.torrent"));
    }
    static boolean isVideo(String name) { return name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|mkv|avi|mov|webm|m4v|mpg|mpeg|ts|3gp|ogv|wmv|flv)"); }
    private static void safeDirectories(Path path) throws IOException {
        Path current = path.getRoot();
        for (Path part : path) { current = current.resolve(part); if (Files.isSymbolicLink(current)) throw new IOException("Symbolic links in torrent destination are not supported"); if (!Files.exists(current)) Files.createDirectory(current); if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid torrent directory"); }
    }
    private static void atomicWrite(Path path, byte[] bytes) throws IOException {
        Path temporary = Files.createTempFile(path.getParent(), "torrent-", ".tmp");
        try { Files.write(temporary, bytes); Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        finally { Files.deleteIfExists(temporary); }
    }
    static SettingsPack settings(boolean localOnly) {
        SettingsPack settings = new SettingsPack().listenInterfaces(localOnly ? "127.0.0.1:0" : "0.0.0.0:0");
        settings.setEnableDht(!localOnly); settings.setEnableLsd(!localOnly);
        settings.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_upnp.swigValue(), false);
        settings.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_natpmp.swigValue(), false);
        return settings;
    }
    synchronized String start(Entry entry) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Torrent start cancelled");
        stop();
        if (!entries.contains(entry)) throw new IOException("Select a video from the torrent");
        selected = entry; cancelled = false; paused = false;
        try {
            session = new SessionManager(); SessionParams parameters = new SessionParams(settings(localOnly)); parameters.setPosixDiskIO(); session.start(parameters);
            AddTorrentParams add = new AddTorrentParams(); add.setTorrentInfo(info); add.setSavePath(folder.resolve("content").toString());
            add.setFlags(add.getFlags().and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv()));
            Priority[] priorities = Priority.array(Priority.IGNORE, info.numFiles()); priorities[entry.index] = Priority.DEFAULT; add.filePriorities(priorities); add.peers(magnetPeers);
            error_code error = new error_code(); handle = new TorrentHandle(session.swig().add_torrent(add.swig(), error));
            if (error.value() != 0) throw new IOException(error.message());
            for (TcpEndpoint peer : magnetPeers) handle.swig().connect_peer(peer.swig());
            // Prefer the beginning, while HTTP reads set precise deadlines for probe/tail/seek.
            handle.setSequentialRange((int) (entry.offset / info.pieceLength()));
            final TorrentHandle sourceHandle = handle; final int pieceLength = info.pieceLength();
            server = new TorrentStreamServer(new TorrentStreamServer.Source() {
                public long length() { return entry.size; }
                public int read(long offset, byte[] bytes, int count) throws IOException { return readVerified(sourceHandle, pieceLength, entry, offset, bytes, count); }
            });
            return server.url();
        } catch (Exception e) { stop(); throw new IOException("Cannot start torrent: " + e.getMessage(), e); }
    }
    private int readVerified(TorrentHandle current, int pieceLength, Entry entry, long offset, byte[] bytes, int count) throws IOException {
        if (offset < 0 || offset >= entry.size) return -1;
        int piece = (int) ((entry.offset + offset) / pieceLength);
        count = (int) Math.min(count, Math.min(entry.size - offset, pieceLength - (entry.offset + offset) % pieceLength));
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
        synchronized (deadlines) {
            if (cancelled || handle != current || Thread.currentThread().isInterrupted()) throw new IOException("Torrent cancelled");
            int references = deadlines.getOrDefault(piece, 0); deadlines.put(piece, references + 1);
            if (references == 0) current.setPieceDeadline(piece, 0);
        }
        waiting.incrementAndGet();
        try {
            while (!cancelled && handle == current && !current.havePiece(piece)) {
                if (System.nanoTime() >= end) throw new IOException("Timed out waiting for torrent data; check peers or resume download");
                try { Thread.sleep(40); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new InterruptedIOException("Torrent request cancelled"); }
            }
            if (cancelled || handle != current) throw new IOException("Torrent cancelled");
            try (RandomAccessFile file = new RandomAccessFile(entry.path.toFile(), "r")) { file.seek(offset); file.readFully(bytes, 0, count); return count; }
        } finally {
            waiting.decrementAndGet();
            synchronized (deadlines) {
                Integer references = deadlines.get(piece);
                // An older stream must not alter the replacement task's deadlines.
                if (handle == current) {
                    if (references != null && references > 1) deadlines.put(piece, references - 1);
                    else { deadlines.remove(piece); if (!cancelled) current.resetPieceDeadline(piece); }
                }
            }
        }
    }
    boolean isBuffering() { return waiting.get() > 0; }
    boolean isPaused() { return paused; }
    synchronized void togglePause() { if (handle != null) { paused = !paused; if (paused) handle.pause(); else handle.resume(); } }
    synchronized String status() {
        if (fetchingMetadata && handle != null) return "Fetching magnet metadata / " + handle.status().numPeers() + " peers / Esc or Cancel task to cancel";
        if (handle == null && selected != null) return "Task cancelled; downloaded files kept";
        if (handle == null || selected == null) return entries.isEmpty() ? "No torrent task" : "Select a video to download and play";
        TorrentStatus status = handle.status();
        if (status.errorCode().getValue() != 0) return "Torrent error: " + status.errorCode().getMessage();
        long[] progress = handle.fileProgress(); long done = progress.length > selected.index ? progress[selected.index] : 0;
        return String.format(Locale.ROOT, "%s %.1f%% / %.1f MiB / %.0f KiB/s / %d peers%s", paused ? "Download paused" : "Torrent", 100.0 * done / selected.size, selected.size / 1048576.0, status.downloadRate() / 1024.0, status.numPeers(), isBuffering() ? " / Buffering" : "");
    }
    synchronized void connectPeer(int port) { handle.swig().connect_peer(new TcpEndpoint("127.0.0.1", port).swig()); }
    synchronized void limitDownload(int bytes) { handle.setDownloadLimit(bytes); }
    synchronized TorrentHandle handle() { return handle; }
    synchronized void stop() {
        cancelled = true; fetchingMetadata = false;
        TorrentStreamServer previous = server; server = null; if (previous != null) previous.close();
        synchronized (deadlines) { deadlines.clear(); handle = null; }
        if (session != null) { session.stop(); session = null; }
        paused = false;
        if (metadataDirectory != null) {
            // Metadata-only sessions must not create payload; do not recursively delete unexpected files.
            try { Files.deleteIfExists(metadataDirectory); } catch (IOException ignored) { }
            metadataDirectory = null;
        }
    }
    @Override public void close() { stop(); }
}
