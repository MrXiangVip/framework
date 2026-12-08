package com.packages.launcher;

import com.android.os.*;
import com.android.view.*;

/** Runs the real launcher surface in a native desktop window. */
public final class DesktopWindowTest {
    public static void main(String[] args) {
        Looper.prepareMainLooper();
        LauncherManagementTest.setup();
        final ViewRootImpl root = new ViewRootImpl(null, 0);
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(640, 800);
        attrs.desktop = true;
        attrs.setTitle("Launcher desktop test");
        root.setView(LauncherManagementTest.surface, attrs, null, 0);
        Handler handler = new Handler(message -> {
            try {
                if (LauncherManagementTest.surface.getWidth() != 1280
                        || LauncherManagementTest.surface.getHeight() != 800)
                    throw new AssertionError("Launcher does not fill native display");
                int code = new ProcessBuilder(args[0], args[1]).inheritIO().start().waitFor();
                if (code != 0) throw new AssertionError("Native desktop contract");
                root.close();
                System.exit(0);
            } catch (Throwable error) { error.printStackTrace(); root.close(); System.exit(1); }
            return true;
        });
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor().schedule(
            () -> handler.sendMessage(handler.obtainMessage(0, null)), 800,
            java.util.concurrent.TimeUnit.MILLISECONDS);
        Looper.loop();
    }
}
