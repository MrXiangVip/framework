package com.packages.video;

import java.io.*;
import java.nio.file.*;

/** Load the pinned JNI library from the application APK, not the host search path. */
final class TorrentRuntime {
    private static boolean loaded;
    static synchronized void load() throws IOException {
        if (loaded) return;
        if (!System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("linux")
                || !(System.getProperty("os.arch").equals("amd64") || System.getProperty("os.arch").equals("x86_64")))
            throw new IOException("Torrent currently requires Linux x86_64");
        try (InputStream in = TorrentRuntime.class.getResourceAsStream("/lib/x86_64/libtorrent4j.so")) {
            if (in == null) throw new IOException("Torrent runtime missing; rebuild video with setup.sh");
            Path dir = Files.createTempDirectory("framework-torrent-jni-"); dir.toFile().deleteOnExit();
            Path library = dir.resolve("libtorrent4j.so"); library.toFile().deleteOnExit();
            Files.copy(in, library);
            System.setProperty("libtorrent4j.jni.path", library.toAbsolutePath().toString());
            org.libtorrent4j.LibTorrent.version(); loaded = true;
        } catch (LinkageError e) { throw new IOException("Cannot load Torrent runtime: " + e.getMessage(), e); }
    }
}
