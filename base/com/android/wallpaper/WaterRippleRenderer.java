package com.android.wallpaper;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/** Shallow water height-field shading: wave superposition, refraction and moving reflections.
 * The bounded simulation grid and precomputed radial directions keep software rendering affordable.
 */
final class WaterRippleRenderer {
    private static final int DROPS = 5, TABLE = 4096;
    private static final float[] SIN = new float[TABLE], GAUSS = new float[1025];
    static {
        for (int i=0;i<TABLE;i++) SIN[i]=(float)Math.sin(i*Math.PI*2/TABLE);
        for (int i=0;i<GAUSS.length;i++) { double q=i/256.0; GAUSS[i]=(float)Math.exp(-q*q*.5); }
    }
    private final int w,h;
    private final BufferedImage water;
    private final int[] pixels, bed;
    private final float[][] distance, directionX, directionY;
    private final float[] front=new float[DROPS], sigma=new float[DROPS], amplitude=new float[DROPS];
    private final int[] offset=new int[DROPS];
    WaterRippleRenderer(int width,int height) {
        double scale=Math.min(1,Math.min(480.0/width,300.0/height));
        w=Math.max(1,(int)Math.round(width*scale)); h=Math.max(1,(int)Math.round(height*scale));
        water=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        pixels=((DataBufferInt)water.getRaster().getDataBuffer()).getData();
        bed=new int[w*h]; distance=new float[DROPS][w*h]; directionX=new float[DROPS][w*h]; directionY=new float[DROPS][w*h];
        float aspect=(float)w/h;
        float[] cx={.23f*aspect,.68f*aspect,.48f*aspect,.83f*aspect,.12f*aspect};
        float[] cy={.27f,.43f,.76f,.82f,.64f};
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int p=y*w+x; float u=(x+.5f)/h,v=(y+.5f)/h;
            // A softly mottled bed makes refraction visible without external bitmap assets.
            float sand=noise(u*14,v*14)*.6f+noise(u*43,v*43)*.25f+noise(u*110,v*110)*.15f;
            float depth=.85f+.16f*v;
            int r=(int)((37+28*sand)*depth),g=(int)((93+37*sand)*depth),b=(int)((91+31*sand)*depth);
            bed[p]=(r<<16)|(g<<8)|b;
            for(int i=0;i<DROPS;i++) {
                float dx=u-cx[i],dy=v-cy[i],r0=(float)Math.sqrt(dx*dx+dy*dy);
                distance[i][p]=r0; directionX[i][p]=dx/Math.max(.001f,r0); directionY[i][p]=dy/Math.max(.001f,r0);
            }
        }
    }
    void render(BufferedImage target,double seconds) {
        // Pulses begin and end with zero amplitude, avoiding a visible reset on each cycle.
        for(int i=0;i<DROPS;i++) {
            double age=(seconds+i*1.91)%11;
            front[i]=(float)(age*.145); sigma[i]=(float)(.055+age*.014);
            amplitude[i]=(float)(.0032*Math.exp(-age*.28)*Math.min(1,age*2)*Math.min(1,(11-age)*2));
            offset[i]=(int)(front[i]*108*TABLE/(Math.PI*2));
        }
        float drift=(float)(seconds*.35);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int p=y*w+x; float u=(float)x/h,v=(float)y/h;
            float nx=.012f*sin(u*17+v*11+drift),ny=.009f*sin(v*19-u*9-drift*.7f);
            for(int i=0;i<DROPS;i++) {
                float d=distance[i][p],q=(d-front[i])/sigma[i],aq=Math.abs(q);
                if(aq>=4) continue;
                int angle=(int)(d*108*TABLE/(Math.PI*2))-offset[i];
                float wave=SIN[angle&(TABLE-1)],slope=amplitude[i]*GAUSS[Math.min(1024,(int)(aq*256))]
                        *(108*SIN[(angle+TABLE/4)&(TABLE-1)]-wave*q/sigma[i])/(1+d*2);
                nx+=slope*directionX[i][p]; ny+=slope*directionY[i][p];
            }
            int bx=Math.max(0,Math.min(w-1,x+(int)(nx*w*.12f))),by=Math.max(0,Math.min(h-1,y+(int)(ny*h*.12f)));
            int color=bed[by*w+bx];
            // Surface normals bend the bed image and modulate reflected sky/light.
            float shade=1+nx*1.65f-ny*2.1f;
            float dot=(.96f-nx*.20f+ny*.18f)/(float)Math.sqrt(1+nx*nx+ny*ny);
            dot=Math.max(0,Math.min(1,dot));
            float spec=dot*dot; spec*=spec; spec*=spec; spec*=spec; spec*=spec; spec*=spec;
            float caustic=Math.max(0,1-Math.abs(sin(u*35+sin(v*17)+drift+nx*9)
                    +sin(v*32+sin(u*21)-drift*.7f+ny*9))*3.5f);
            caustic=caustic*caustic*caustic*.13f;
            float light=spec*85+caustic*100;
            int r=clamp(((color>>>16)&255)*shade+light*.8f);
            int g=clamp(((color>>>8)&255)*shade+light);
            int b=clamp((color&255)*shade+light*1.1f);
            pixels[p]=(r<<16)|(g<<8)|b;
        }
        Graphics2D g=target.createGraphics();
        try { g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(water,0,0,target.getWidth(),target.getHeight(),null); }
        finally { g.dispose(); }
    }
    private static int clamp(float value) { return Math.max(0,Math.min(255,(int)value)); }
    private static float sin(float angle) { return SIN[((int)(angle*(TABLE/(Math.PI*2))))&(TABLE-1)]; }
    private static float noise(float x,float y) {
        int ix=(int)Math.floor(x),iy=(int)Math.floor(y); float fx=x-ix,fy=y-iy;
        fx=fx*fx*(3-2*fx); fy=fy*fy*(3-2*fy);
        float a=hash(ix,iy)*(1-fx)+hash(ix+1,iy)*fx,b=hash(ix,iy+1)*(1-fx)+hash(ix+1,iy+1)*fx;
        return a*(1-fy)+b*fy;
    }
    private static float hash(int x,int y) { int n=x*374761393+y*668265263; n=(n^(n>>>13))*1274126177; return ((n^(n>>>16))&65535)/65535f; }
}
