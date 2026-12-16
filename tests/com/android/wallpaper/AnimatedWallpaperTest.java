package com.android.wallpaper;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

public final class AnimatedWallpaperTest {
    public static void main(String[] args) throws Exception {
        Path temp=Files.createTempDirectory("animated-wallpaper-test-");
        WallpaperStore store=new WallpaperStore(temp.resolve("wallpaper.properties"));
        String[] ids={"ripples","stars","fireflies","particles"};
        BufferedImage sheet=new BufferedImage(960,600,BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g=sheet.createGraphics();
        try {
            for(int i=0;i<ids.length;i++) {
                String id=ids[i]; store.save(WallpaperStore.builtin(id));
                if(!new WallpaperStore(temp.resolve("wallpaper.properties")).load().builtin.equals(id)) throw new AssertionError("Persistence: "+id);
                AnimatedWallpaper scene=new AnimatedWallpaper(id,480,300);
                BufferedImage a=new BufferedImage(480,300,BufferedImage.TYPE_INT_RGB), b=new BufferedImage(480,300,BufferedImage.TYPE_INT_RGB);
                scene.render(a,0); scene.render(b,2.5);
                if(hash(a)==hash(b)) throw new AssertionError("No motion: "+id);
                BufferedImage repeat=new BufferedImage(480,300,BufferedImage.TYPE_INT_RGB);
                new AnimatedWallpaper(id,480,300).render(repeat,2.5);
                if(hash(repeat)!=hash(b)) throw new AssertionError("Nondeterministic timeline: "+id);
                if(hash(store.render(store.load(),480,300))!=hash(a)) throw new AssertionError("Preview not matching renderer: "+id);
                g.drawImage(b,(i%2)*480,(i/2)*300,null);
                g.setColor(java.awt.Color.WHITE); g.drawString(id,(i%2)*480+12,(i/2)*300+22);
                for(int[] size:new int[][]{{320,720},{1280,240},{1,1}}) {
                    BufferedImage frame=new BufferedImage(size[0],size[1],BufferedImage.TYPE_INT_RGB);
                    new AnimatedWallpaper(id,size[0],size[1]).render(frame,36000.5);
                }
            }
            ImageIO.write(sheet,"png",new java.io.File("out/settings-tests/animated-scenes.png"));
            store.save(WallpaperStore.builtin("dusk"));
            if(AnimatedWallpaper.supports(store.load().builtin)) throw new AssertionError("Static profile became animated");
        } finally {
            g.dispose();
            try(java.util.stream.Stream<Path> files=Files.walk(temp)) {
                for(Path file:(Iterable<Path>)files.sorted(java.util.Comparator.reverseOrder())::iterator) Files.delete(file);
            }
        }
        System.out.println("PASS animated scenes: motion, deterministic time, profile restart, preview parity, portrait/ultrawide, static compatibility");
    }
    static long hash(BufferedImage image) {
        long result=1;
        for(int y=0;y<image.getHeight();y++) for(int x=0;x<image.getWidth();x++) result=31*result+image.getRGB(x,y);
        return result;
    }
}
