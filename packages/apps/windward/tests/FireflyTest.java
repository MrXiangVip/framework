package com.packages.windward;

import java.awt.image.*;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;
import static org.lwjgl.opengl.GL11.*;

public final class FireflyTest {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    static int[] pixels(BufferedImage image){return ((DataBufferInt)image.getRaster().getDataBuffer()).getData();}
    static MountainFireflies population(double x,double z){
        MountainFireflies f=new MountainFireflies();f.update(PlanetTerrain.select(x,z),x,z);return f;
    }
    static void rules(){
        MountainPlanet.seed=0;
        MountainFireflies f=population(0,12),again=population(0,12);
        check(f.active().size()>20&&f.active().size()<=MountainFireflies.MAX_ACTIVE,"Camp has bounded groves");
        check(f.active().size()==again.active().size(),"Seeded population repeats");
        boolean moving=false;
        for(int i=0;i<f.active().size();i++){
            MountainFireflies.Spawn spawn=f.active().get(i),copy=again.active().get(i);
            check(spawn.x==copy.x&&spawn.z==copy.z&&spawn.phase==copy.phase,"Deterministic spawn identity");
            MountainFireflies.Sample day=MountainFireflies.sample(spawn,0),night=MountainFireflies.sample(spawn,2250);
            check(day.brightness==0,"Daytime fireflies fully hidden");
            check(night.brightness>=0&&night.brightness<=1,"Night brightness bounded");
            MountainFireflies.Sample same=MountainFireflies.sample(spawn,2250),later=MountainFireflies.sample(spawn,2251);
            check(night.position.sub(same.position).length()==0&&night.brightness==same.brightness,"Frozen simulation freezes fireflies");
            moving|=night.position.sub(later.position).length()>.01;
        }
        check(moving,"Fireflies drift with simulation time");
        check(!MountainFireflies.habitat(175,-130),"No underwater lake spawns");
        check(population(0,Math.PI*MountainPlanet.RADIUS/2-1).active().isEmpty(),"No polar fireflies");
        for(double x:new double[]{-3141,0,900,3141})check(population(x,200).active().size()<=MountainFireflies.MAX_ACTIVE,"Bounded distant population");
        System.out.println("PASS: seeded fireflies, habitat, day/night, motion and frozen simulation");
    }
    static void graphics()throws Exception{
        MountainWorld w=new MountainWorld();w.x=-3;w.z=9;w.y=w.floor();
        MountainCamera camera=new MountainCamera();camera.yaw=.15;camera.pitch=.3;camera.distance=10;
        try(MountainRenderer renderer=new MountainRenderer()){
            renderer.open(w);
            renderer.firefliesEnabled=false;int[] day=pixels(renderer.render(w,camera));
            renderer.firefliesEnabled=true;check(Arrays.equals(day,pixels(renderer.render(w,camera))),"Day scene unchanged");
            w.time=2250;
            renderer.firefliesEnabled=false;BufferedImage dark=renderer.render(w,camera);
            renderer.firefliesEnabled=true;BufferedImage glow=renderer.render(w,camera);
            int changed=0,brighter=0;int[] a=pixels(dark),b=pixels(glow);
            for(int i=0;i<a.length;i++)if(a[i]!=b[i]){
                changed++;
                int lightA=((a[i]>>16)&255)+((a[i]>>8)&255)+(a[i]&255);
                int lightB=((b[i]>>16)&255)+((b[i]>>8)&255)+(b[i]&255);
                if(lightB>lightA)brighter++;
            }
            check(changed>500&&brighter>500,"Night fireflies visibly brighten scene: "+changed+" / "+brighter);
            check(glIsEnabled(GL_LIGHT2),"Nearby fireflies provide actual terrain/character lighting");
            ImageIO.write(dark,"png",new File("out/windward-tests/fireflies-night-before.png"));
            ImageIO.write(glow,"png",new File("out/windward-tests/fireflies-night.png"));
            w.paused=true;check(Arrays.equals(b,pixels(renderer.render(w,camera))),"Paused night is pixel stable");
            renderer.culling=false;check(Arrays.equals(b,pixels(renderer.render(w,camera))),"Fireflies preserve scene culling equivalence");
            renderer.culling=true;w.time+=1;check(!Arrays.equals(b,pixels(renderer.render(w,camera))),"Night animation advances");
            camera.globe=true;renderer.render(w,camera);
            for(int i=0;i<4;i++)check(!glIsEnabled(GL_LIGHT2+i),"Globe disables local firefly lights");
            camera.globe=false;w.time=0;renderer.render(w,camera);
            for(int i=0;i<4;i++)check(!glIsEnabled(GL_LIGHT2+i),"Dawn clears night lights");
            check(glGetError()==GL_NO_ERROR,"No firefly GL errors");
        }
        System.out.println("PASS: firefly night lighting, daytime equality, culling, pause, animation and GL state");
    }
    public static void main(String[] args)throws Exception{rules();if(Arrays.asList(args).contains("--graphics"))graphics();}
}
