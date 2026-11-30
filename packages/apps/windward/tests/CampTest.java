package com.packages.windward;

import java.io.File;
import javax.imageio.ImageIO;

public final class CampTest {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        MountainAssets assets=new MountainAssets(CampTest.class.getClassLoader());
        MountainWorld w=new MountainWorld();
        for(MountainCamp.Prop p:MountainCamp.PROPS){
            MountainAssets.Model m=assets.load(p.model);check(m.height()>0&&m.triangles>0,"Camp model loads");
            check(m.triangles<2000,"Only selected LOD is loaded");
            w.y=MountainWorld.ground(p.x,p.z);check(w.blocked(p.x,p.z),"Camp prop blocks traversal: "+p.model);
        }
        check(MountainAmbience.fireGain(MountainCamp.FIRE_X,MountainCamp.FIRE_Z)>.6,"Fire audible nearby");
        check(MountainAmbience.fireGain(100,100)==0,"Fire silent far away");
        try(MountainAmbience audio=new MountainAmbience(assets)){
            check(audio.wind.samples.length>MountainAmbience.RATE,"Real wind PCM decodes");
            check(audio.fire.samples.length>MountainAmbience.RATE,"Real fire PCM decodes");
            check(audio.bird.samples.length>0,"Real bird PCM decodes");
            w.reset();MountainAmbience.Listener running=new MountainAmbience.Listener(w);
            long energy=0;for(int i=0;i<1000;i++)energy+=Math.abs((int)audio.mix(i/(double)MountainAmbience.RATE,running));
            check(energy>0,"Mixer produces audible signal");
            w.paused=true;MountainAmbience.Listener paused=new MountainAmbience.Listener(w);
            for(int i=0;i<1000;i++)check(audio.mix(i*.01,paused)==0,"Pause silences ambience");
            w.paused=false;w.journey.summaryOpen=true;check(audio.mix(5,new MountainAmbience.Listener(w))==0,"Summary silences ambience");
            w.reset();check(audio.mix(1,new MountainAmbience.Listener(w))==audio.mix(1,running),"Restart reproduces audio timeline");
            w.x=400;w.z=400;check(new MountainAmbience.Listener(w).forest==0,"Woodland birds fade outside habitat");
        }
        System.out.println("PASS: camp meshes/LOD/collisions, real PCM decode, distance falloff, pause/summary, reset and bird habitat");
        if(java.util.Arrays.asList(args).contains("--audio")){
            try(MountainAmbience audio=new MountainAmbience(assets)){
                w.reset();audio.update(w);audio.start();
                java.util.concurrent.atomic.AtomicReference<Throwable> failure=new java.util.concurrent.atomic.AtomicReference<>();
                Thread owner=null;
                for(Thread candidate:Thread.getAllStackTraces().keySet())if(candidate.getName().equals("windward-audio"))owner=candidate;
                if(owner!=null){
                    owner.setUncaughtExceptionHandler((thread,error)->failure.set(error));
                    Thread.sleep(150);audio.close();owner.join(5000);
                    check(!owner.isAlive(),"Closing camp releases audio owner");
                    check(failure.get()==null,"Audio cleanup must not throw: "+failure.get());
                }
            }
            System.out.println("PASS: audio device owner shuts down without cleanup exceptions");
        }
        if(args.length>0){w.reset();w.x=-10;w.z=14;w.y=MountainWorld.ground(w.x,w.z);MountainCamera camera=new MountainCamera();camera.yaw=0;camera.pitch=.7;camera.distance=13;
            try(MountainRenderer renderer=new MountainRenderer()){
                renderer.open(w);w.time=.2;ImageIO.write(renderer.render(w,camera),"png",new File("out/windward-tests/camp-expanded.png"));
                w.paused=true;java.awt.image.BufferedImage first=renderer.render(w,camera),second=renderer.render(w,camera);
                int[] a=((java.awt.image.DataBufferInt)first.getRaster().getDataBuffer()).getData(),b=((java.awt.image.DataBufferInt)second.getRaster().getDataBuffer()).getData();
                check(java.util.Arrays.equals(a,b),"Paused flame/light/worker must be pixel-stable");
            }
        }
    }
}
