package com.packages.video;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Accessed on the player's I/O executor. File identity prevents resuming replaced videos. */
final class PlaybackHistory {
    private final Path file = Paths.get(System.getProperty("framework.video.history",
            Paths.get(System.getProperty("user.home"), ".framework", "video-history.properties").toString()));
    private final Properties entries = new Properties();
    private boolean loaded;
    private void load() throws IOException {
        if (loaded) return;
        if (Files.exists(file)) try (InputStream in = Files.newInputStream(file)) { entries.load(in); }
        loaded = true;
    }
    private String key(Path video) throws IOException {
        return video.toRealPath() + "|" + Files.size(video) + "|" + Files.getLastModifiedTime(video).toMillis();
    }
    double position(VideoEngine.Media media) throws IOException {
        load();
        try {
            double seconds = Double.parseDouble(entries.getProperty(media.input.startsWith("http:") ? "torrent:" + media.file.toString() : key(media.file), "0"));
            return Double.isFinite(seconds) && seconds >= 5 && seconds < media.duration - 5 ? seconds : 0;
        } catch (NumberFormatException e) { return 0; }
    }
    void save(VideoEngine.Media media, double position, int volume) throws IOException {
        load();
        if (media != null) {
            String key = media.input.startsWith("http:") ? "torrent:" + media.file.toString() : key(media.file);
            if (position < 5 || position >= media.duration - 5) entries.remove(key);
            else entries.setProperty(key, Double.toString(position));
        }
        entries.setProperty("volume", Integer.toString(volume));
        if (entries.size() > 201) {
            Iterator<Object> keys = new ArrayList<>(entries.keySet()).iterator();
            while (entries.size() > 201 && keys.hasNext()) { Object key = keys.next(); if (!key.equals("volume")) entries.remove(key); }
        }
        Path absolute = file.toAbsolutePath(); Files.createDirectories(absolute.getParent());
        Path temporary = Files.createTempFile(absolute.getParent(), "video-history-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temporary)) { entries.store(out, "Video playback history"); }
            try { Files.move(temporary, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
    int volume() throws IOException {
        load();
        try { return Math.max(0, Math.min(100, Integer.parseInt(entries.getProperty("volume", "80")))); }
        catch (NumberFormatException e) { return 80; }
    }
}
