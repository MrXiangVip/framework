package com.android.hardware.camera;

import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;

/** Framework client. Capture and device ownership live in CameraService. */
public final class CameraManager {
    public CameraDevice openCamera(boolean demo) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),
                    Integer.getInteger("framework.camera.port", 10003)), 3000);
            socket.setSoTimeout(15000);
            DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF("CAMERA/1"); output.writeBoolean(demo); output.flush();
            if (!input.readBoolean()) throw new IOException(input.readUTF());
            return new CameraDevice(socket, input, output);
        } catch (IOException e) { socket.close(); throw e; }
    }

    public static final class CameraDevice implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream input;
        private final DataOutputStream output;
        private volatile boolean closed;
        private CameraDevice(Socket socket, DataInputStream input, DataOutputStream output) {
            this.socket = socket; this.input = input; this.output = output;
        }
        /** Pull one preview frame; also used as the current snapshot for capture. */
        public synchronized BufferedImage nextFrame() throws IOException {
            if (closed) throw new IOException("Camera is closed");
            output.writeByte(1); output.flush();
            if (!input.readBoolean()) throw new IOException(input.readUTF());
            int width = input.readInt(), height = input.readInt();
            if (width < 1 || height < 1 || width > 1920 || height > 1080)
                throw new IOException("Invalid camera frame dimensions");
            int[] pixels = new int[width * height];
            for (int i = 0; i < pixels.length; i++) pixels[i] = input.readInt();
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, width, height, pixels, 0, width);
            return image;
        }
        @Override public void close() {
            closed = true;
            try { socket.close(); } catch (IOException ignored) { }
        }
    }
}
