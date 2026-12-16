package com.android.wallpaper;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Visual artifact and a warmed software-render timing report, without hardware-specific assertions. */
public final class WaterRippleTest {
    public static void main(String[] args) throws Exception {
        File dir=new File("out/settings-tests/water-frames"); dir.mkdirs();
        AnimatedWallpaper scene=new AnimatedWallpaper("ripples",640,400);
        BufferedImage frame=new BufferedImage(640,400,BufferedImage.TYPE_INT_RGB);
        BufferedImage sheet=new BufferedImage(1280,800,BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g=sheet.createGraphics();
        try {
            for(int i=0;i<48;i++) {
                scene.render(frame,i*.1);
                ImageIO.write(frame,"png",new File(dir,String.format("%03d.png",i)));
                if(i%12==0) { int index=i/12; g.drawImage(frame,(index%2)*640,(index/2)*400,null); }
            }
            ImageIO.write(sheet,"png",new File("out/settings-tests/water-ripples.png"));
            BufferedImage before=new BufferedImage(640,400,BufferedImage.TYPE_INT_RGB),after=new BufferedImage(640,400,BufferedImage.TYPE_INT_RGB);
            scene.render(before,10.999); scene.render(after,11.001);
            long delta=0;
            for(int y=0;y<400;y++) for(int x=0;x<640;x++) {
                int a=before.getRGB(x,y),b=after.getRGB(x,y);
                for(int shift:new int[]{0,8,16}) delta+=Math.abs(((a>>>shift)&255)-((b>>>shift)&255));
            }
            if(delta/(640.0*400*3)>2) throw new AssertionError("Water pulse discontinuity at cycle boundary");
            AnimatedWallpaper desktop=new AnimatedWallpaper("ripples",1280,800);
            BufferedImage full=new BufferedImage(1280,800,BufferedImage.TYPE_INT_RGB);
            for(int i=0;i<10;i++) desktop.render(full,i*.05);
            long start=System.nanoTime();
            for(int i=0;i<30;i++) desktop.render(full,1+i*.05);
            System.out.printf("PASS water pulse continuity; warmed 1280x800 render: %.1f ms/frame%n",(System.nanoTime()-start)/30e6);
        } finally { g.dispose(); }
    }
}
