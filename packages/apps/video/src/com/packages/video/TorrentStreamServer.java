package com.packages.video;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** A single capability URL, loopback only. Sources must never return unverified bytes. */
final class TorrentStreamServer implements AutoCloseable {
    interface Source {
        long length();
        int read(long offset, byte[] bytes, int count) throws IOException;
    }
    private final HttpServer server;
    private final ExecutorService workers;
    private final String path = "/" + UUID.randomUUID() + "/video";
    TorrentStreamServer(Source source) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        workers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(8), r -> {
            Thread t = new Thread(r, "torrent-http"); t.setDaemon(true); return t;
        }, new ThreadPoolExecutor.AbortPolicy());
        server.setExecutor(workers);
        server.createContext(path, exchange -> serve(exchange, source));
        server.start();
    }
    String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + path; }
    private void serve(HttpExchange x, Source source) throws IOException {
        try {
            if (!x.getRequestURI().getPath().equals(path)) { x.sendResponseHeaders(404, -1); return; }
            String method = x.getRequestMethod();
            if (!method.equals("GET") && !method.equals("HEAD")) { x.getResponseHeaders().set("Allow", "GET, HEAD"); x.sendResponseHeaders(405, -1); return; }
            long size = source.length(), first = 0, last = size - 1;
            String range = x.getRequestHeaders().getFirst("Range");
            if (range != null) {
                try {
                    if (!range.matches("bytes=([0-9]+-[0-9]*|-[0-9]+)")) throw new IllegalArgumentException();
                    String[] ends = range.substring(6).split("-", -1);
                    if (ends[0].isEmpty()) { long suffix = Long.parseLong(ends[1]); if (suffix <= 0) throw new IllegalArgumentException(); first = Math.max(0, size - suffix); }
                    else { first = Long.parseLong(ends[0]); if (!ends[1].isEmpty()) last = Math.min(last, Long.parseLong(ends[1])); }
                    if (first > last || first >= size) throw new IllegalArgumentException();
                } catch (IllegalArgumentException e) { x.getResponseHeaders().set("Content-Range", "bytes */" + size); x.sendResponseHeaders(416, -1); return; }
            }
            long remaining = last - first + 1;
            x.getResponseHeaders().set("Accept-Ranges", "bytes");
            x.getResponseHeaders().set("Content-Type", "application/octet-stream");
            x.getResponseHeaders().set("Content-Length", Long.toString(remaining));
            if (range != null) x.getResponseHeaders().set("Content-Range", "bytes " + first + "-" + last + "/" + size);
            if (method.equals("HEAD") || remaining == 0) { x.sendResponseHeaders(range == null ? 200 : 206, -1); return; }
            x.sendResponseHeaders(range == null ? 200 : 206, remaining);
            byte[] bytes = new byte[65536];
            try (OutputStream out = x.getResponseBody()) {
                while (remaining > 0) {
                    int count = source.read(first, bytes, (int) Math.min(bytes.length, remaining));
                    if (count <= 0) throw new EOFException("Torrent stream incomplete");
                    out.write(bytes, 0, count); first += count; remaining -= count;
                }
            }
        } catch (IOException ignored) { /* Broken pipe, cancellation or unavailable pieces: terminate, never fill with zeroes. */ }
        finally { x.close(); }
    }
    @Override public void close() { server.stop(0); workers.shutdownNow(); }
}
