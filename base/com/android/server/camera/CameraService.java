package com.android.server.camera;

import com.android.server.SystemService;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** System-server camera endpoint. Idle/disconnected clients release their HAL session. */
public final class CameraService extends SystemService implements AutoCloseable {
    private final ServerSocket server;
    interface HalFactory { CameraHal open() throws IOException; }
    private final HalFactory liveFactory;
    private final AtomicBoolean liveBusy = new AtomicBoolean();
    private final java.util.Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = new ThreadPoolExecutor(0, 8, 30, TimeUnit.SECONDS,
            new SynchronousQueue<Runnable>(), r -> { Thread t = new Thread(r, "camera-session"); t.setDaemon(true); return t; });
    public CameraService(int port) throws IOException {
        this(port, () -> new V4l2CameraHal(System.getProperty("framework.camera.device", "/dev/video0")));
    }
    CameraService(int port, HalFactory factory) throws IOException {
        liveFactory = factory;
        server = new ServerSocket(port, 8, InetAddress.getLoopbackAddress());
        Thread accept = new Thread(this::acceptLoop, "camera-service");
        accept.setDaemon(true); accept.start();
    }
    public int getPort() { return server.getLocalPort(); }
    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept(); clients.add(socket);
                try { workers.execute(() -> serve(socket)); }
                catch (RejectedExecutionException e) { clients.remove(socket); socket.close(); }
            } catch (IOException e) { if (!server.isClosed()) System.err.println("CameraService: " + e); }
        }
    }
    private void serve(Socket socket) {
        boolean ownsLive = false;
        CameraHal hal = null;
        try (Socket client = socket) {
            client.setSoTimeout(15000);
            DataInputStream input = new DataInputStream(client.getInputStream());
            DataOutputStream output = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()));
            try {
                if (!"CAMERA/1".equals(input.readUTF())) throw new IOException("Unsupported camera protocol");
                boolean demo = input.readBoolean();
                if (!demo) {
                    ownsLive = liveBusy.compareAndSet(false, true);
                    if (!ownsLive) throw new IOException("Camera is already in use");
                }
                hal = demo ? new DemoCameraHal() : liveFactory.open();
                output.writeBoolean(true); output.flush();
            } catch (IOException | LinkageError e) {
                output.writeBoolean(false); output.writeUTF("Cannot open camera: " + e.getMessage()); output.flush(); return;
            }
            while (input.readByte() == 1) {
                try {
                    BufferedImage frame = hal.nextFrame();
                    output.writeBoolean(true); output.writeInt(frame.getWidth()); output.writeInt(frame.getHeight());
                    int[] pixels = frame.getRGB(0, 0, frame.getWidth(), frame.getHeight(), null, 0, frame.getWidth());
                    for (int pixel : pixels) output.writeInt(pixel);
                    output.flush();
                } catch (IOException e) {
                    output.writeBoolean(false); output.writeUTF("Camera capture failed: " + e.getMessage()); output.flush(); return;
                }
            }
        } catch (IOException ignored) { /* Disconnect or idle timeout ends the session. */ }
        finally {
            if (hal != null) hal.close();
            if (ownsLive) liveBusy.set(false);
            clients.remove(socket);
        }
    }
    @Override public void close() throws IOException {
        server.close();
        for (Socket client : clients) client.close();
        workers.shutdownNow();
    }
}
