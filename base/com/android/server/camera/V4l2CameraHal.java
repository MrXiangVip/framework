package com.android.server.camera;

import java.awt.image.BufferedImage;
import java.io.IOException;

/** Native streaming capture; no external media process. Owned by one service session. */
public final class V4l2CameraHal implements CameraHal {
    private long handle;
    public V4l2CameraHal(String device) throws IOException {
        try { NativeLibrary.load(); }
        catch (UnsatisfiedLinkError e) { throw new IOException("Cannot load V4L2 camera library", e); }
        handle = nativeOpen(device);
    }
    @Override public synchronized BufferedImage nextFrame() throws IOException {
        int[] pixels = nativeRead(handle);
        BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 640, 480, pixels, 0, 640);
        return image;
    }
    @Override public synchronized void close() {
        if (handle != 0) { nativeClose(handle); handle = 0; }
    }
    private static class NativeLibrary {
        static { System.loadLibrary("camera"); }
        static void load() { }
    }
    private static native long nativeOpen(String device) throws IOException;
    private static native int[] nativeRead(long handle) throws IOException;
    private static native void nativeClose(long handle);
}
