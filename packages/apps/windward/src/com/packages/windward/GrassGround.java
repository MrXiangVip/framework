package com.packages.windward;

import java.awt.image.BufferedImage;
import java.util.Random;

/** Deterministic ground detail, built once from the original palette texture. */
final class GrassGround {
    static BufferedImage detail(BufferedImage source){
        int size=512;BufferedImage image=new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB);
        Random random=new Random(0x4752415353L);
        for(int y=0;y<size;y++)for(int x=0;x<size;x++){
            int rgb=source.getRGB(x*source.getWidth()/size,y*source.getHeight()/size);
            double value=((rgb>>8&255)-116)*.65+(random.nextDouble()-.5)*16;
            image.setRGB(x,y,color(92+value,119+value,57+value*.65));
        }
        // Fine, short fibres; wrap strokes across texture edges for a seamless repeat.
        for(int i=0;i<30000;i++){
            int x=random.nextInt(size),y=random.nextInt(size),length=2+random.nextInt(6),lean=random.nextInt(5)-2;
            double light=random.nextDouble()*30-15;
            int rgb=color(91+light,119+light,54+light*.6);
            for(int j=0;j<length;j++)image.setRGB((x+lean*j/length+size)%size,(y+j)%size,rgb);
        }
        return image;
    }
    private static int color(double r,double g,double b){return (int)MountainCamera.clamp(r,0,255)<<16|(int)MountainCamera.clamp(g,0,255)<<8|(int)MountainCamera.clamp(b,0,255);}
    static double variation(MountainPlanet.Vec n){
        double x=n.x*MountainPlanet.RADIUS,y=n.y*MountainPlanet.RADIUS,z=n.z*MountainPlanet.RADIUS;
        return .5+.25*Math.sin(x*.11+y*.07+z*.09)+.25*Math.sin(x*.31-y*.17+z*.23);
    }
    static boolean path(double x,double z){
        return MountainVillage.path(x,z)||Math.abs(x)<50&&Math.abs(z)<50&&(Math.abs(x-MountainWorld.pathX(z))<2.2||(z>-11&&z<-3&&Math.abs(x-(-7*(-3-z)/8))<1.7));
    }
    static boolean accepts(MountainWorld w,double x,double z){
        if(x>16&&x<28&&z>-33&&z<-15)return false;
        if(path(x,z)||ExpeditionBiome.clearing(x,z)||MountainTraversal.inside(x,z,.6)||Math.hypot(x-MountainVillage.MILL_X,z-MountainVillage.MILL_Z)<2.9)return false;
        if(MountainWorld.ground(x,z)<MountainPlanet.WATER+.45)return false;
        for(MountainWorld.Obstacle o:w.props)if(Math.hypot(x-o.x,z-o.z)<o.r+.4)return false;
        for(MountainWorld.Obstacle o:w.rocks)if(Math.hypot(x-o.x,z-o.z)<o.r+.4)return false;
        return true;
    }
}
