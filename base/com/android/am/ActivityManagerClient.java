package com.android.am;

import java.io.*;
import java.net.*;

/** Desktop IPC proxy: application processes ask SystemServer to resolve and start an Activity. */
public final class ActivityManagerClient {
    private ActivityManagerClient() {}

    public static java.util.List<com.android.pm.LauncherActivityInfo> getLauncherActivities() {
        return queryApplications(2);
    }

    public static java.util.List<com.android.pm.LauncherActivityInfo> getDisabledApplications() {
        return queryApplications(4);
    }

    private static java.util.List<com.android.pm.LauncherActivityInfo> queryApplications(int operation) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),
                    Integer.getInteger("framework.ams.port", 10001)), 3000);
            socket.setSoTimeout(10000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeInt(operation);
            output.flush();
            DataInputStream input = new DataInputStream(socket.getInputStream());
            if (input.readInt() != 0) throw new IllegalStateException(input.readUTF());
            int count = input.readInt();
            if (count < 0 || count > 10000) throw new IOException("Invalid launcher entry count");
            java.util.List<com.android.pm.LauncherActivityInfo> result = new java.util.ArrayList<>();
            for (int i = 0; i < count; i++) result.add(com.android.pm.LauncherActivityInfo.readFrom(input));
            return java.util.Collections.unmodifiableList(result);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot query SystemServer applications", e);
        }
    }
    public static void removeApplication(String packageName) { changeApplication(packageName, "delete"); }
    public static void disableApplication(String packageName) { changeApplication(packageName, "disable"); }
    public static void enableApplication(String packageName) { changeApplication(packageName, "enable"); }

    private static void changeApplication(String packageName, String action) {
        if (packageName == null || packageName.trim().isEmpty()) throw new IllegalArgumentException("Missing package name");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),
                    Integer.getInteger("framework.ams.port", 10001)), 3000);
            socket.setSoTimeout(15000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeInt(3); output.writeUTF(packageName); output.writeUTF(action); output.flush();
            DataInputStream input = new DataInputStream(socket.getInputStream());
            if (input.readInt() != 0) throw new IllegalStateException(input.readUTF());
        } catch (IOException e) { throw new IllegalStateException("Cannot change application: " + packageName, e); }
    }

    public static void startActivity(String activityName) {
        if (activityName == null || activityName.trim().isEmpty()) throw new IllegalArgumentException("Missing Activity name");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),
                    Integer.getInteger("framework.ams.port", 10001)), 3000);
            socket.setSoTimeout(10000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeInt(1);
            output.writeUTF(activityName);
            output.flush();
            DataInputStream input = new DataInputStream(socket.getInputStream());
            if (input.readInt() != 0) throw new IllegalStateException(input.readUTF());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot request SystemServer to start " + activityName, e);
        }
    }
}
