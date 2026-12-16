package com.android.server.camera;

import com.android.hardware.camera.CameraManager;
import com.android.hardware.camera.CameraManager.CameraDevice;
import com.packages.camera.CameraCapture;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

public class CameraServiceTest {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static void await(AtomicInteger value, int target) throws Exception {
        long end = System.nanoTime() + 3000000000L;
        while (value.get() != target && System.nanoTime() < end) Thread.sleep(10);
        check(value.get() == target, "HAL session released");
    }
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            System.setProperty("framework.camera.port", args[0]);
            try (CameraDevice device = new CameraManager().openCamera(true)) {
                check(device.nextFrame().getHeight() == 480, "Cross-process preview");
            }
            return;
        }
        AtomicInteger active = new AtomicInteger();
        try (CameraService service = new CameraService(0, () -> {
            active.incrementAndGet();
            return new CameraHal() {
                public BufferedImage nextFrame() { return new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB); }
                public void close() { active.decrementAndGet(); }
            };
        })) {
            System.setProperty("framework.camera.port", "" + service.getPort());
            Process child = new ProcessBuilder(
                    System.getProperty("java.home") + "/bin/java", "-Djava.awt.headless=true",
                    "-cp", System.getProperty("java.class.path"), CameraServiceTest.class.getName(),
                    "" + service.getPort()).inheritIO().start();
            check(child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS), "Client process completed");
            check(child.exitValue() == 0, "Cross-process camera client");
            CameraManager manager = new CameraManager();
            try (CameraDevice live = manager.openCamera(false)) {
                check(active.get() == 1, "Service opened HAL");
                try { manager.openCamera(false).close(); throw new AssertionError("Busy camera accepted"); }
                catch (IOException expected) { check(expected.getMessage().contains("already in use"), "Busy error"); }
                check(live.nextFrame().getWidth() == 640, "Live HAL frame transported");
                try (CameraDevice demo = manager.openCamera(true)) {
                    BufferedImage first = demo.nextFrame(), second = demo.nextFrame();
                    check(first.getRGB(62, 140) != second.getRGB(62, 140), "Demo animation transported");
                    Path dir = Files.createTempDirectory("camera-photo-test");
                    File photo = CameraCapture.savePhoto(first, dir.toFile());
                    check(ImageIO.read(photo).getWidth() == 640, "Saved JPEG decodes");
                    Files.delete(photo.toPath()); Files.delete(dir);
                }
            }
            await(active, 0);
            try (CameraDevice reopened = manager.openCamera(false)) { check(reopened.nextFrame() != null, "Reopen after disconnect"); }
            await(active, 0);
            CameraCapture capture = new CameraCapture(); capture.start(true);
            long end = System.nanoTime() + 3000000000L;
            while (capture.getFrame() == null && System.nanoTime() < end) Thread.sleep(10);
            check(capture.getFrame() != null, "Application receives service preview");
            capture.close(); check(capture.isClosed(), "Application capture closes");
        }
        try (CameraService service = new CameraService(0)) {
            System.setProperty("framework.camera.port", "" + service.getPort());
            System.setProperty("framework.camera.device", "/dev/framework-camera-missing");
            for (int i = 0; i < 2; i++) {
                try { new CameraManager().openCamera(false).close(); throw new AssertionError("Missing camera accepted"); }
                catch (IOException expected) { check(expected.getMessage().contains("V4L2"), "Native open error reaches application"); }
            }
            System.setProperty("framework.camera.device", "/dev/null");
            try { new CameraManager().openCamera(false).close(); throw new AssertionError("Non-video device accepted"); }
            catch (IOException expected) { check(expected.getMessage().contains("V4L2"), "Capability query failure"); }
            try (CameraDevice demo = new CameraManager().openCamera(true)) { check(demo.nextFrame() != null, "Service survives native failures"); }
        }
        System.out.println("Camera service, HAL errors, ownership, preview and JPEG tests passed");
    }
}
