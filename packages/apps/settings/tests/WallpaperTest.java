package com.packages.settings;

import com.android.os.*;
import com.android.view.*;
import com.android.widget.*;
import com.android.wallpaper.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Native Settings clicks plus a real Launcher controller, sharing an isolated wallpaper profile. */
public final class WallpaperTest {
    private static SettingsView settings;
    private static WallpaperView panel;
    private static ViewRootImpl root;
    private static com.packages.launcher.Launcher launcher;
    private static WallpaperStore store;
    private static Path directory, original, config;
    private static String driver;
    private static ServerSocket server;
    private static int stage, liveIndex;
    private static final String[] LIVE = {"ripples","stars","fireflies","particles"};
    private static long liveFrame;
    private static long hash(BufferedImage image) {
        long value=1; for(int y=350;y<600;y+=2) for(int x=1050;x<1260;x+=2) value=31*value+image.getRGB(x,y); return value;
    }
    private static boolean desktopScene(String id) {
        BufferedImage actual=frame(), expected=WallpaperRenderer.builtin(id,1280,800);
        long difference=0; int samples=0;
        // Empty right edge, away from application icons, cards and Toasts.
        for(int y=300;y<600;y+=3) for(int x=1230;x<1275;x+=3) {
            int a=actual.getRGB(x,y), b=expected.getRGB(x,y);
            for(int shift:new int[]{0,8,16}) { difference+=Math.abs(((a>>>shift)&255)-((b>>>shift)&255)); samples++; }
        }
        return difference < samples*(id.equals("ripples") ? 14L : 4L);
    }
    private static long deadline;
    private static final int PHOTO = 0xff143f66;
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static void createLauncher() {
        launcher = new com.packages.launcher.Launcher() {
            private final com.android.res.Resources resources = new com.android.res.Resources();
            @Override public com.android.res.Resources getResources() { return resources; }
        };
        launcher.attach(null, null, null, null); launcher.performCreate(); frame();
    }
    private static BufferedImage frame() { return ViewRootImpl.renderToImage(launcher.getWindow().getDecorView(), 1280, 800); }
    private static boolean desktop(int color) { return frame().getRGB(1000,400) == color; }
    private static void screenshot(String name, boolean desktop) throws Exception {
        BufferedImage image = desktop ? frame() : ViewRootImpl.renderToImage(settings, 640, 800);
        ImageIO.write(image, "png", new File("out/settings-tests/" + name + ".png"));
    }
    private static void click(String id) throws Exception {
        View child = settings.findViewById(id); check(child != null && child.getWidth() > 0, "Visible control " + id);
        int x = child.getWidth()/2, y = child.getHeight()/2;
        for (View v = child; v != settings; v = (View) v.getParent()) { x += v.getLeft(); y += v.getTop(); }
        String pid = java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        check(new ProcessBuilder(driver,pid,"1",""+x,""+y,"0").inheritIO().start().waitFor() == 0, "X11 event");
    }
    private static void file(String filename) throws Exception {
        for (int i = 0; i < 8; i++) {
            Button button = (Button) settings.findViewById("wallpaper_file_" + i);
            if (button.getText().equals(filename)) { click("wallpaper_file_" + i); return; }
        }
        throw new AssertionError("File not found in picker: " + filename);
    }
    private static void tick() throws Exception {
        check(System.nanoTime() < deadline, "Wallpaper timeout at stage " + stage);
        if (settings.isBusy() || panel.isBusy()) return;
        int mountain = WallpaperRenderer.builtin("mountain",1280,800).getRGB(1000,400);
        switch (stage) {
            case 0: click("wallpaper"); break;
            case 1: click("wallpaper_dusk"); break;
            case 2: check(!Files.exists(config), "Preview does not apply configuration"); screenshot("wallpaper-preview",false); click("wallpaper_apply"); break;
            case 3:
                if (!store.load().builtin.equals("dusk") || !desktop(WallpaperRenderer.builtin("dusk",1280,800).getRGB(1000,400))) return;
                screenshot("wallpaper-desktop-dusk",true); click("wallpaper_choose"); break;
            case 4: screenshot("wallpaper-picker",false); file("bad.png"); break;
            case 5: check(panel.status().contains("操作失败") && !store.load().isImage(), "Bad file leaves current wallpaper intact"); file("sample.png"); break;
            case 6: check(!store.load().isImage(), "Imported preview requires Apply"); screenshot("wallpaper-local-preview",false); click("wallpaper_apply"); break;
            case 7:
                if (!store.load().isImage() || !desktop(PHOTO)) return;
                Files.delete(original); check(store.render(store.load(),100,100).getRGB(50,50) == PHOTO, "Source file no longer needed");
                screenshot("wallpaper-desktop-photo",true); launcher.performDestroy(); createLauncher(); break;
            case 8:
                if (!desktop(PHOTO)) return;
                screenshot("wallpaper-desktop-restarted",true);
                Files.write(directory.resolve("wallpapers").resolve(store.load().file), new byte[]{1,2,3}); break;
            case 9:
                if (!desktop(mountain)) return;
                check(store.load().isImage(), "Fallback does not overwrite bad profile"); screenshot("wallpaper-desktop-fallback",true);
                click("wallpaper_mountain"); break;
            case 10: click("wallpaper_apply"); break;
            case 11:
                check(!store.load().isImage() && store.load().builtin.equals("mountain"), "Default restored explicitly");
                for (int[] size : new int[][]{{640,800},{800,480}}) {
                    ImageIO.write(ViewRootImpl.renderToImage(settings,size[0],size[1]), "png",new File("out/settings-tests/wallpaper-settings-"+size[0]+"x"+size[1]+".png"));
                    check(settings.findViewById("wallpaper_apply").getWidth() > 0, "Responsive Apply control");
                }
                ViewRootImpl.renderToImage(settings,640,800);
                click("wallpaper_"+LIVE[0]); break;
            case 12:
                check(store.load().builtin.equals(liveIndex==0?"mountain":LIVE[liveIndex-1]), "Live preview must not apply");
                screenshot("wallpaper-live-preview-"+LIVE[liveIndex],false);
                click("wallpaper_apply"); break;
            case 13:
                if(!store.load().builtin.equals(LIVE[liveIndex]) || !desktopScene(LIVE[liveIndex])) return;
                liveFrame=hash(frame()); break;
            case 14:
                if(hash(frame())==liveFrame) return;
                screenshot("wallpaper-live-desktop-"+LIVE[liveIndex],true);
                liveIndex++;
                if(liveIndex<LIVE.length) { click("wallpaper_"+LIVE[liveIndex]); stage=12; return; }
                launcher.performDestroy(); createLauncher(); break;
            case 15:
                check(store.load().builtin.equals("particles"), "Live profile restart"); if(!desktopScene("particles")) return; liveFrame=hash(frame()); break;
            case 16:
                if(hash(frame())==liveFrame) return;
                settings.close(); launcher.performDestroy(); root.close(); server.close(); break;
            case 17:
                for (Thread thread : Thread.getAllStackTraces().keySet()) if (thread.isAlive() && thread.getName().equals("launcher-layout")) return;
                try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
                    for (Path path : (Iterable<Path>) paths.sorted(java.util.Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
                }
                System.out.println("PASS: X11 wallpaper presets, preview-only selection, file picker, corrupt import, Apply, automatic desktop update, source deletion, restart, missing/corrupt fallback responsive settings and all four live wallpaper selections/previews/apply/restart"); System.exit(0); break;
        }
        stage++;
    }
    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper(); driver = args[0]; directory = Files.createTempDirectory("wallpaper-ui-test-");
        config = directory.resolve("wallpaper.properties"); original = directory.resolve("sample.png");
        System.setProperty("user.home",directory.toString()); System.setProperty("framework.wallpaper.file",config.toString());
        System.setProperty("framework.settings.file",directory.resolve("settings.properties").toString());
        System.setProperty("framework.launcher.layout",directory.resolve("layout.properties").toString());
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        System.setProperty("framework.ams.port", "" + server.getLocalPort());
        Thread service = new Thread(() -> {
            String[] names = {"browser","filebrowser","video","calendar","clock","camera","gallery","settings","contact","messager","mqchat"};
            String[] labels = {"浏览器","文件","视频","日历","时钟","相机","图库","设置","联系人","消息","聊天"};
            try {
                while (!server.isClosed()) try (Socket socket = server.accept()) {
                    DataInputStream in = new DataInputStream(socket.getInputStream()); DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                    check(in.readInt() == 2, "Launcher app query"); out.writeInt(0); out.writeInt(names.length);
                    for (int i = 0; i < names.length; i++) {
                        String apk = "out/system/app/" + names[i] + "/" + names[i] + ".apk";
                        new com.android.pm.LauncherActivityInfo("com.packages." + names[i], "test." + names[i], labels[i],
                            new File(apk).isFile() ? "res/drawable/icon.png" : "", apk, true, false).writeTo(out);
                    }
                    out.flush();
                }
            } catch (SocketException error) { if (!server.isClosed()) throw new RuntimeException(error); }
            catch (IOException error) { throw new RuntimeException(error); }
        }); service.setDaemon(true); service.start();
        BufferedImage image = new BufferedImage(320,200,BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics(); g.setColor(new java.awt.Color(PHOTO)); g.fillRect(0,0,320,200); g.dispose(); ImageIO.write(image,"png",original.toFile());
        Files.write(directory.resolve("bad.png"),new byte[]{1,2,3}); store = new WallpaperStore(config);
        createLauncher(); settings = new SettingsView(null,null); panel = (WallpaperView) settings.findViewById("wallpaper_panel");
        root = new ViewRootImpl(null,0); root.setView(settings,new WindowManager.LayoutParams(640,800),null,0);
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(55);
        Handler handler = new Handler(message -> { try { tick(); } catch(Throwable error) { error.printStackTrace(); System.exit(1); } return true; });
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(() -> handler.sendMessage(handler.obtainMessage(0,null)),300,180,TimeUnit.MILLISECONDS); Looper.loop();
    }
}
