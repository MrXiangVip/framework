package com.android.wallpaper;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.Random;

/** Deterministic procedural scenes. One cached background; callers own/reuse frame buffers. */
public final class AnimatedWallpaper {
    private final String id;
    private final int width, height;
    private final BufferedImage background;
    private final WaterRippleRenderer water;
    private final double[] x = new double[110], y = new double[110], phase = new double[110], speed = new double[110];
    public static boolean supports(String id) {
        return "ripples".equals(id) || "stars".equals(id) || "fireflies".equals(id) || "particles".equals(id);
    }
    public AnimatedWallpaper(String id, int width, int height) {
        if (!supports(id)) throw new IllegalArgumentException("Unknown animated wallpaper: " + id);
        if (width < 1 || height < 1 || (long)width * height > 16777216) throw new IllegalArgumentException("Invalid wallpaper size");
        this.id = id; this.width = width; this.height = height;
        water = "ripples".equals(id) ? new WaterRippleRenderer(width,height) : null;
        Random random = new Random(1701);
        for (int i=0;i<x.length;i++) { x[i]=random.nextDouble(); y[i]=random.nextDouble(); phase[i]=random.nextDouble()*Math.PI*2; speed[i]=.5+random.nextDouble(); }
        background = new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=background.createGraphics();
        try {
            g.scale(width/1280.0,height/800.0);
            int top="ripples".equals(id)?0x123c52:"particles".equals(id)?0x181a42:0x071329;
            int bottom="ripples".equals(id)?0x267e89:"fireflies".equals(id)?0x173e39:"particles".equals(id)?0x293a5a:0x243250;
            g.setPaint(new GradientPaint(0,0,new Color(top),0,800,new Color(bottom))); g.fillRect(0,0,1280,800);
            g.setTransform(new AffineTransform());
            double scale=Math.max(width/1280.0,height/800.0);
            g.translate((width-1280*scale)/2,(height-800*scale)/2); g.scale(scale,scale);
            if (id.equals("stars")) {
                Graphics2D haze=(Graphics2D)g.create();
                try {
                    haze.translate(680,220); haze.rotate(-.2); haze.scale(1,.32);
                    haze.setPaint(new RadialGradientPaint(new Point2D.Double(0,0),600,
                            new float[]{0,1},new Color[]{new Color(123,152,210,40),new Color(123,152,210,0)}));
                    haze.fill(new Ellipse2D.Double(-600,-600,1200,1200));
                } finally { haze.dispose(); }
            }
            if (id.equals("fireflies")) {
                g.setColor(new Color(0xd9e9cf)); g.fillOval(1000,72,66,66);
                for(int layer=0;layer<3;layer++) {
                    Path2D hills=new Path2D.Double(); hills.moveTo(0,800); hills.lineTo(0,520+layer*80);
                    for(int i=0;i<=16;i++) hills.lineTo(i*80,520+layer*80+Math.sin(i*.65+layer)*45);
                    hills.lineTo(1280,800); hills.closePath();
                    g.setColor(new Color(new int[]{0x163a3e,0x103331,0x0b2928}[layer])); g.fill(hills);
                }
                g.setColor(new Color(0x09221f));
                for(int i=0;i<60;i++) { int px=i*23; g.drawLine(px,800,px+12,740-(i*19%55)); }
            }
        } finally { g.dispose(); }
    }
    /** Elapsed monotonic seconds: motion is independent of frame rate and wall-clock adjustments. */
    public void render(BufferedImage target, double seconds) {
        if(target.getWidth()!=width || target.getHeight()!=height) throw new IllegalArgumentException("Frame size mismatch");
        if (water != null) { water.render(target,seconds); return; }
        Graphics2D g=target.createGraphics();
        try {
            g.drawImage(background,0,0,null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            // Uniform transform preserves circles on portrait and ultrawide displays; crop the scene.
            double scale=Math.max(width/1280.0,height/800.0);
            g.translate((width-1280*scale)/2,(height-800*scale)/2); g.scale(scale,scale);
            if(id.equals("stars")) stars(g,seconds);
            else if(id.equals("fireflies")) fireflies(g,seconds);
            else particles(g,seconds);
        } finally { g.dispose(); }
    }
    private void stars(Graphics2D g,double t) {
        for(int i=0;i<110;i++) {
            double px=(x[i]*1280+t*speed[i]*1.8)%1280, py=(y[i]*800+t*speed[i]*.35)%800;
            int alpha=(int)(95+155*(.5+.5*Math.sin(t*speed[i]+phase[i])));
            double r=i%9==0?2:1;
            if(i%9==0) glow(g,px,py,7,new Color(160,198,255),alpha/2);
            g.setColor(new Color(220,234,255,alpha)); g.fill(new Ellipse2D.Double(px-r,py-r,r*2,r*2));
        }
        double cycle=t%13;
        if(cycle<1.4) {
            double px=940-cycle*330,py=90+cycle*160;
            for(int j=0;j<18;j++) { g.setColor(new Color(198,226,255,Math.max(0,180-j*10))); g.fill(new Ellipse2D.Double(px+j*5,py-j*2.4,2.5,2.5)); }
        }
    }
    private void fireflies(Graphics2D g,double t) {
        for(int i=0;i<40;i++) {
            double px=x[i]*1280+Math.sin(t*.32*speed[i]+phase[i])*34;
            double py=240+y[i]*520+Math.cos(t*.45+phase[i])*24;
            int alpha=(int)(35+210*Math.pow(.5+.5*Math.sin(t*1.3*speed[i]+phase[i]),2));
            glow(g,px,py,12,new Color(187,246,108),alpha);
            g.setColor(new Color(234,255,173,alpha)); g.fill(new Ellipse2D.Double(px-1.5,py-1.5,3,3));
        }
    }
    private void particles(Graphics2D g,double t) {
        double[] px=new double[48], py=new double[48];
        for(int i=0;i<48;i++) {
            px[i]=(x[i]*1280+Math.sin(t*.15+phase[i])*48+1280)%1280;
            py[i]=800-((y[i]*800+t*speed[i]*10)%800);
        }
        g.setStroke(new BasicStroke(1));
        for(int i=0;i<48;i++) {
            for(int j=i+1;j<48;j++) { double distance=Point2D.distance(px[i],py[i],px[j],py[j]);
                if(distance<140) { g.setColor(new Color(131,183,229,(int)(40*(1-distance/140)))); g.draw(new Line2D.Double(px[i],py[i],px[j],py[j])); }
            }
            Color color=i%3==0?new Color(228,174,233):new Color(126,219,237);
            glow(g,px[i],py[i],9,color,140);
            g.setColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),200)); g.fill(new Ellipse2D.Double(px[i]-2,py[i]-2,4,4));
        }
    }
    private static void glow(Graphics2D g,double x,double y,float radius,Color color,int alpha) {
        g.setPaint(new RadialGradientPaint(new Point2D.Double(x,y),radius,new float[]{0,1},
                new Color[]{new Color(color.getRed(),color.getGreen(),color.getBlue(),Math.min(255,alpha)),new Color(color.getRed(),color.getGreen(),color.getBlue(),0)}));
        g.fill(new Ellipse2D.Double(x-radius,y-radius,radius*2,radius*2));
    }
}
