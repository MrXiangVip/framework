package com.packages.systemui;
import com.android.os.*;
import com.android.view.*;
import com.android.res.Resources;
import java.io.*;
import java.net.*;

/** Native X11 event routing, panel lifecycle, workarea and real settings IPC contract. */
public final class SystemUITest {
    static SystemUI ui;
    static ViewRootImpl app, desktop;
    static String driver;
    static volatile boolean settingsStarted;
    static int stage;
    static void check(String... args) throws Exception {
        String[] cmd=new String[args.length+1]; cmd[0]=driver; System.arraycopy(args,0,cmd,1,args.length);
        if(new ProcessBuilder(cmd).inheritIO().start().waitFor()!=0) throw new AssertionError("Native contract");
    }
    public static void main(String[] args) throws Exception {
        driver=args[0]; Looper.prepareMainLooper();
        ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
        System.setProperty("framework.ams.port",String.valueOf(server.getLocalPort()));
        Thread ipc=new Thread(() -> {
            try(Socket s=server.accept()) {
                DataInputStream in=new DataInputStream(s.getInputStream());
                if(in.readInt()!=1 || !in.readUTF().equals("com.packages.settings.MainActivity")) throw new AssertionError("Settings IPC");
                new DataOutputStream(s.getOutputStream()).writeInt(0); settingsStarted=true;
            } catch(Exception e) { throw new RuntimeException(e); }
        }); ipc.setDaemon(true); ipc.start();
        desktop=new ViewRootImpl(null,0);
        WindowManager.LayoutParams dp=new WindowManager.LayoutParams(); dp.desktop=true; dp.setTitle("SystemUI test desktop");
        desktop.setView(new View(null,null) { protected void onDraw(com.android.graphics.Canvas c) { c.drawColor(0xff70879c); c.drawText("Framework Desktop",48,100,28,0xffffffff); } },dp,null,0);
        app=new ViewRootImpl(null,0);
        WindowManager.LayoutParams ap=new WindowManager.LayoutParams(640,800); ap.setTitle("SystemUI test app");
        app.setView(new View(null,null) { protected void onDraw(com.android.graphics.Canvas c) { c.drawColor(0xffe0e8ed); c.drawText("Application window",40,90,24,0xff243851); } },ap,null,0);
        ui=new SystemUI() { @Override public Resources getResources() { return new Resources(); } };
        ui.attach(null,null,null,null); ui.performCreate();
        ui.getWindowManager().addView(ui.getWindow().getDecorView(),ui.getWindow().getAttributes());
        Handler steps=new Handler() { @Override public void handleMessage(Message message) {
            try {
                switch(stage++) {
                    case 0: check("closed","bar"); break;
                    case 1: check("panel","panel"); break;
                    case 2:
                        if(ui.isDestroyed()) throw new AssertionError("Closing panel destroyed status bar");
                        check("closed","bar"); break;
                    case 3: check("panel","settings"); break;
                    case 4:
                        if(!settingsStarted) throw new AssertionError("Settings action did not reach AMS");
                        check("closed");
                        ui.getWindowManager().removeView(ui.getWindow().getDecorView()); break;
                    case 5:
                        check("released"); app.close(); desktop.close(); server.close();
                        System.out.println("PASS SystemUI bar/panel/input/settings IPC/workarea/lifecycle"); System.exit(0);
                }
                sendNext(this); // schedule after current UI events drain
            } catch(Throwable e) { e.printStackTrace(); System.exit(1); }
        } };
        steps.sendMessageDelayed(steps.obtainMessage(0,null),700);
        Looper.loop();
    }
    static void sendNext(Handler handler) { handler.sendMessageDelayed(handler.obtainMessage(0,null),500); }
}
