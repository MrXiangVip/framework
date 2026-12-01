package com.packages.windward;

import java.io.File;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.*;
import javax.imageio.ImageIO;

/** Portable pack integration: real LODs, walkable bridge, habitats, sound and GL scenes. */
public final class ExpeditionTest {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    static double hit(float[] v,int i,double x,double z){
        double ax=v[i],az=v[i+2],bx=v[i+8],bz=v[i+10],cx=v[i+16],cz=v[i+18];
        double den=(bz-cz)*(ax-cx)+(cx-bx)*(az-cz);if(Math.abs(den)<1e-8)return Double.NEGATIVE_INFINITY;
        double a=((bz-cz)*(x-cx)+(cx-bx)*(z-cz))/den,b=((cz-az)*(x-cx)+(ax-cx)*(z-cz))/den;
        return a>=-1e-6&&b>=-1e-6&&a+b<=1+1e-6?a*v[i+1]+b*v[i+9]+(1-a-b)*v[i+17]:Double.NEGATIVE_INFINITY;
    }
    public static void main(String[] args)throws Exception {
        MountainAssets assets=new MountainAssets(ExpeditionTest.class.getClassLoader());
        for(String name:ExpeditionAssets.MODELS){
            MountainAssets.Model model=assets.load(name);check(model.triangles>0&&model.triangles<1800,"Bounded single LOD: "+name);
            for(MountainAssets.Part part:model.parts)if(!name.equals("coast-bird")){
                check(!part.name.toLowerCase(Locale.ROOT).startsWith("col_"),"Collider mesh excluded");
                try(java.io.InputStream in=assets.resource("textures/"+ExpeditionAssets.texture(name,part)+".png")){
                    BufferedImage image=ImageIO.read(in);check(image!=null,"Mapped model material: "+name);
                    check(name.equals("coast-bird")||Math.max(image.getWidth(),image.getHeight())<=1024,"Portable texture budget: "+name);
                }
            }
        }
        MountainAssets.Model bridge=assets.load("wood-bridge");double scale=ExpeditionBiome.BRIDGE_HEIGHT/bridge.height();
        int hits=0;for(double z=-6.5;z<=6.5;z+=.25){
            double y=Double.NEGATIVE_INFINITY;
            // A foot spans the small gaps between planks; sample its support footprint.
            for(double dx:new double[]{-.15,0,.15})for(double dz:new double[]{-.15,0,.15})
                for(MountainAssets.Part part:bridge.parts)for(int i=0;i<part.vertices.length;i+=24)
                    y=Math.max(y,hit(part.vertices,i,(bridge.minX+bridge.maxX)/2+dx/scale,(z+dz)/scale+(bridge.minZ+bridge.maxZ)/2));
            if(!Double.isFinite(y))continue;hits++;
            double mesh=ExpeditionBiome.BRIDGE_BASE+(y-bridge.minY)*scale;
            check(Math.abs(mesh-ExpeditionBiome.bridgeFloor(80,-60+z))<.22,"Bridge support follows real planks: "+z);
        }
        check(hits>25,"Bridge deck geometry sampled through plank gaps");
        MountainWorld w=new MountainWorld();w.x=80;w.z=-52;w.y=w.floor();
        for(int i=0;i<700&&w.z>-68;i++){
            w.step(0,1,false,0);check(!w.swimming(),"Cross bridge without falling into creek");check(w.y>=w.floor()-.001,"Bridge contact remains above support");
        }
        check(w.z<-67,"Player can cross entire bridge");
        check(w.staticSolidAt(81.6,-60,0),"Bridge rails block lateral exit");
        check(!w.staticSolidAt(52,-38,MountainWorld.ground(52,-38)),"Arch opening stays walkable");
        check(MountainWorld.ground(80,-60)<MountainPlanet.WATER,"Creek runs under bridge");
        Set<Integer> materials=new HashSet<>();Set<String> plants=new HashSet<>();
        for(int z=-180;z<-50;z+=3)for(int x=60;x<250;x+=3)materials.add(ExpeditionBiome.material(x,z));
        for(long seed:new long[]{0,123456,987654321}){
            MountainPlanet.seed=seed;w.terrain.clear();w.reset();check(w.lakeProps.size()>5,"Reachable coast survives planet seed: "+seed);
            for(PlanetTerrain.Prop p:w.lakeProps){plants.add(p.model);
                if(p.model.startsWith("palm-"))check(MountainWorld.ground(p.x,p.z)>MountainPlanet.WATER,"Palm roots on dry bank");
                if(p.model.equals("lotus"))check(MountainWorld.ground(p.x,p.z)<MountainPlanet.WATER&&p.r==0,"Lotus belongs to water, without collision");
            }
        }
        MountainPlanet.seed=0;w.terrain.clear();w.reset();
        check(materials.containsAll(Arrays.asList(2,3,4,5)),"Meadow, sand, wet sand and muddy bank all used");
        check(plants.containsAll(Arrays.asList("palm-coconut","palm-fan","coast-rock","lotus")),"Both coast tree species, rocks and aquatic flowers spawn");
        try(MountainAmbience audio=new MountainAmbience(assets)){
            check(audio.creek.samples.length<=MountainAmbience.RATE*24&&audio.waterfall.samples.length<=MountainAmbience.RATE*24,"Bounded water PCM");
            Set<Integer> hashes=new HashSet<>();for(MountainAmbience.Sound sound:audio.footsteps){check(sound.samples.length>100,"Real footsteps decode");hashes.add(Arrays.hashCode(sound.samples));}
            check(hashes.size()==5,"Five distinct surface recordings");
            w.x=80;w.z=-60;w.y=w.floor();check(MountainAmbience.surface(w)==3,"Bridge uses wood footstep sound");
            check(ExpeditionBiome.waterGain(80,-60)>0,"Creek audible at bridge");
            w.paused=true;check(audio.mix(1,new MountainAmbience.Listener(w))==0,"Pause silences water and footsteps");
        }
        System.out.println("PASS: Grasslands/Caribbean LODs and materials, real bridge support/crossing, coast seeds, aquatic placement and surface audio");
        if(Arrays.asList(args).contains("--graphics"))graphics(w);
    }
    static void graphics(MountainWorld w)throws Exception {
        String[] names={"grasslands","ruins","creek-bridge","tropical-shore","waterfall","relic-chest","north-pole","south-pole","camp-noon","camp-dusk","camp-night"};
        double[][] views={{-9,3,-.4,.5,13},{51,-32,0,.35,15},{80,-53,.5,.5,15},{140,-102,1.15,.35,15},{65,-55,0,.35,10},{-17,-20,0,.4,10},{0,Math.PI*500-8,0,.35,16},{0,-Math.PI*500+8,0,.35,16},{0,12,0,.35,12},{0,12,0,.35,12},{0,12,0,.35,12}};
        double noonBrightness=0;
        try(MountainRenderer renderer=new MountainRenderer()){
            renderer.open(w);
            for(int i=0;i<views.length;i++){
                w.reset();w.x=views[i][0];w.z=views[i][1];w.y=w.floor();w.time=i==8?450:i==9?1350:i==10?2250:5;if(i==5)w.journey.treasure=true;
                MountainCamera camera=new MountainCamera();camera.yaw=views[i][2];camera.pitch=views[i][3];camera.distance=views[i][4];
                renderer.render(w,camera);BufferedImage image=renderer.render(w,camera);
                renderer.culling=false;BufferedImage uncropped=renderer.render(w,camera);renderer.culling=true;
                check(Arrays.equals(((DataBufferInt)image.getRaster().getDataBuffer()).getData(),((DataBufferInt)uncropped.getRaster().getDataBuffer()).getData()),"New scene bounds do not hide geometry: "+names[i]);
                if(i==8||i==10){
                    long total=0;int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
                    for(int rgb:pixels)total+=(rgb>>16&255)+(rgb>>8&255)+(rgb&255);
                    double brightness=(double)total/pixels.length;
                    if(i==8)noonBrightness=brightness;else check(brightness<noonBrightness*.65,"Night scene substantially darker than noon");
                }
                ImageIO.write(image,"png",new File("out/windward-tests/"+names[i]+".png"));
                w.paused=true;int[] a=((DataBufferInt)renderer.render(w,camera).getRaster().getDataBuffer()).getData();
                int[] b=((DataBufferInt)renderer.render(w,camera).getRaster().getDataBuffer()).getData();
                check(Arrays.equals(a,b),"Paused water, waterfall, birds and chest are stable: "+names[i]);
                if(i==3){w.time+=3;int[] c=((DataBufferInt)renderer.render(w,camera).getRaster().getDataBuffer()).getData();check(!Arrays.equals(a,c),"Water/bird animation changes with simulation time");}
            }
            check(org.lwjgl.opengl.GL11.glGetError()==0,"No GL errors in new biomes");
        }
        System.out.println("PASS: expedition and polar rendered scenes, animated water and pause stability");
    }
}
