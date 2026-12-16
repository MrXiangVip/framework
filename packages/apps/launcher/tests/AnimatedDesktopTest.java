package com.packages.launcher;
import com.android.os.*;
import com.android.view.*;
import com.android.wallpaper.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.*;

/** Real controller/handler/worker scheduling, including buffer ownership and pause/resume. */
public final class AnimatedDesktopTest {
    static LauncherSurface surface;
    static DesktopWallpaper controller;
    static WallpaperStore store;
    static long previous, paused, deadline;
    static int stage;
    static Path dir;
    static long frame() {
        BufferedImage image=ViewRootImpl.renderToImage(surface,1280,800);
        long hash=1;
        // Wallpaper-only area, outside desktop text/card plates.
        for(int y=350;y<600;y+=2) for(int x=1050;x<1260;x+=2) hash=31*hash+image.getRGB(x,y);
        return hash;
    }
    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper(); dir=Files.createTempDirectory("animated-desktop-test-");
        System.setProperty("framework.wallpaper.file",dir.resolve("wallpaper.properties").toString());
        store=WallpaperStore.userStore(); store.save(WallpaperStore.builtin("particles"));
        surface=new LauncherSurface(null,new LauncherSurface.Actions() { public void change(com.android.pm.LauncherActivityInfo app,String action) {} });
        frame(); controller=new DesktopWallpaper(surface,message -> { throw new AssertionError(message); });
        deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        Handler steps=new Handler() { @Override public void handleMessage(Message message) {
            try {
                if(System.nanoTime()>deadline) throw new AssertionError("Animation stage timeout "+stage);
                long hash=frame();
                switch(stage) {
                    case 0: previous=hash; stage++; break;
                    case 1: if(hash==previous) break; controller.setPaused(true); stage++; break;
                    case 2: paused=hash; stage++; break;
                    case 3: if(hash!=paused) throw new AssertionError("Frames changed while paused"); controller.setPaused(false); stage++; break;
                    case 4: if(hash==paused) break; store.save(WallpaperStore.builtin("ocean")); stage++; break;
                    case 5:
                        int pixel=ViewRootImpl.renderToImage(surface,1280,800).getRGB(1100,400);
                        if(pixel!=WallpaperRenderer.builtin("ocean",1280,800).getRGB(1100,400)) break;
                        previous=hash; stage++; break;
                    case 6: if(hash!=previous) throw new AssertionError("Static wallpaper keeps animating"); controller.close(); stage++; break;
                    case 7:
                        if(hash!=previous) throw new AssertionError("Frame changed after close");
                        try(java.util.stream.Stream<Path> files=Files.walk(dir)) { for(Path file:(Iterable<Path>)files.sorted(java.util.Comparator.reverseOrder())::iterator) Files.delete(file); }
                        System.out.println("PASS animated desktop worker: live frames, pause/resume, static switch, close cleanup"); System.exit(0);
                }
                sendMessageDelayed(obtainMessage(0,null),300);
            } catch(Throwable error) { error.printStackTrace(); controller.close(); System.exit(1); }
        }};
        steps.sendMessageDelayed(steps.obtainMessage(0,null),300); Looper.loop();
    }
}
