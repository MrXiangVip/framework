package com.packages.camera;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import javax.imageio.ImageIO;

/** One capture session. Frames are immutable after publication to the UI. */
public final class CameraCapture implements AutoCloseable {
    public static final int WIDTH = 640, HEIGHT = 480;
    private volatile BufferedImage frame;
    private volatile String status = "Opening camera...";
    private volatile boolean closed;
    private com.android.hardware.camera.CameraManager.CameraDevice device;
    private boolean demoMode;
    private Thread worker;


    public synchronized void start(boolean demo) {
        if (closed || worker != null) throw new IllegalStateException("Capture session already started or closed");
        demoMode = demo;
        worker = new Thread(() -> {
            try {
                cameraLoop();
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            catch (IOException | RuntimeException e) {
                if (!closed) { frame = null; status = "Camera unavailable: " + e.getMessage(); }
            } finally { if (device != null) device.close(); }
        }, "camera-capture");
        worker.setDaemon(true); worker.start();
    }
    public BufferedImage getFrame() { return frame; }
    public String getStatus() { return status; }
    public boolean isClosed() { return closed; }

    private void cameraLoop() throws IOException, InterruptedException {
        try (com.android.hardware.camera.CameraManager.CameraDevice camera =
                new com.android.hardware.camera.CameraManager().openCamera(demoMode)) {
            synchronized (this) {
                if (closed) return;
                device = camera;
            }
            while (!closed) {
                BufferedImage next = camera.nextFrame();
                if (closed) return;
                frame = next;
                status = demoMode ? "DEMO | Generated preview, not a camera" : "LIVE | CameraService / V4L2 | 640 x 480";
                Thread.sleep(100);
            }
        }
    }
    public static File savePhoto(BufferedImage snapshot, File directory) throws IOException {
        if (snapshot == null) throw new IOException("No preview frame available");
        Path folder = directory.toPath(); Files.createDirectories(folder);
        String prefix = "IMG_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")) + "_";
        Path file = Files.createTempFile(folder, prefix, ".jpg");
        boolean complete = false;
        try {
            if (!ImageIO.write(snapshot, "jpeg", file.toFile())) throw new IOException("JPEG writer unavailable");
            complete = true;
            return file.toFile();
        } finally { if (!complete) Files.deleteIfExists(file); }
    }
    @Override public synchronized void close() {
        closed = true;
        if (device != null) device.close();
        if (worker != null) worker.interrupt();
    }
}
