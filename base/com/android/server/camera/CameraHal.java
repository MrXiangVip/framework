package com.android.server.camera;

import java.awt.image.BufferedImage;
import java.io.IOException;

/** Device backend contract, independent of the application and service transport. */
public interface CameraHal extends AutoCloseable {
    BufferedImage nextFrame() throws IOException;
    @Override void close();
}
