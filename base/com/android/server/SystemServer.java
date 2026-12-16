/*
*源码路径:  frameworks/base/services/java/com/android/server/SystemServer.java
* */
package com.android.server;

import com.android.am.ActivityManagerService;
import com.android.app.ActivityThread;
import com.android.content.Context;
import com.android.input.InputManagerService;
import com.android.os.Looper;
import com.android.pm.Installer;
import com.android.pm.PackageManagerService;
import com.android.policy.PhoneWindowManager;
import com.android.util.Log;
import com.android.wm.WindowManagerService;

import java.io.IOException;

public final class SystemServer {

    private static String TAG = "SystemServer.";
    private ActivityManagerService mActivityManagerService;
    private PackageManagerService mPackageManagerService;
    private WindowManagerService wm = null;

    private Context mSystemContext;
    private boolean mOnlyCore;
    private boolean mFirstBoot;
    InputManagerService inputManager = null;

    Installer installer ;
    public static void main(String[] args) {
        Log.d(TAG, "main start");
        new SystemServer().run();
    }

    public SystemServer() {

    }

    private void run() {
        Log.d(TAG, "run");
        Looper.prepareMainLooper();
        createSystemContext();
        try {
            startBootstrapServices();
            startCoreServices();
            startOtherServices();

        } catch (Exception e) {
            throw new IllegalStateException("SystemServer startup failed", e);
        }
        Looper.loop();

    }

    private void startBootstrapServices() {
        try {
            mActivityManagerService = ActivityManagerService.getInstance();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot publish ActivityManager service", e);
        }
        installer = new Installer();
        mPackageManagerService = PackageManagerService.main(mSystemContext, installer, false, mOnlyCore);
        mActivityManagerService.setPackageManagerService(mPackageManagerService);
    }

    private void startCoreServices() {
        try {
            new com.android.server.camera.CameraService(Integer.getInteger("framework.camera.port", 10003));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot publish CameraService", e);
        }
    }

    private void startOtherServices() {
        final Context context = mSystemContext;

        mActivityManagerService.systemReady();
        WindowManagerService wm = null;
        wm = WindowManagerService.main(context, inputManager, !mFirstBoot, mOnlyCore,
                new PhoneWindowManager(), mActivityManagerService.mActivityTaskManager);
    }

    private void createSystemContext() {
        ActivityThread activityThread = ActivityThread.systemMain();
        mSystemContext = activityThread.getSystemContext();

    }
}