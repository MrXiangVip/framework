package com.packages.windward;

import java.io.*;
import javax.sound.sampled.*;

/** One audio owner, bounded PCM loops, and immutable listener snapshots from simulation. */
final class MountainAmbience implements AutoCloseable {
    static final int RATE=22050;
    static final AudioFormat FORMAT=new AudioFormat(RATE,16,1,true,false);
    static final class Sound {
        final short[] samples;
        Sound(short[] samples){this.samples=samples;}
        static Sound load(MountainAssets assets,String name)throws Exception{
            try(InputStream resource=assets.resource("audio/"+name+".wav");
                AudioInputStream source=AudioSystem.getAudioInputStream(new BufferedInputStream(resource));
                AudioInputStream pcm=AudioSystem.getAudioInputStream(FORMAT,source)){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] block=new byte[8192];int n;
                while((n=pcm.read(block))!=-1){bytes.write(block,0,n);if(bytes.size()>RATE*2*120)throw new IOException("Ambient sound exceeds two minutes");}
                byte[] raw=bytes.toByteArray();if(raw.length<4||raw.length%2!=0)throw new IOException("Invalid ambient PCM");
                short[] samples=new short[raw.length/2];for(int i=0;i<samples.length;i++)samples[i]=(short)((raw[i*2]&255)|(raw[i*2+1]<<8));
                return new Sound(samples);
            }
        }
        double loop(double seconds){
            int fade=Math.min(RATE/5,samples.length/4),period=samples.length-fade;
            double index=((seconds*RATE)%period+period)%period;int i=(int)index;
            double value=samples[i];
            if(i<fade){double t=index/fade;value=samples[period+i]*(1-t)+value*t;}
            return value;
        }
        double once(double seconds){
            int i=(int)(seconds*RATE);if(seconds<0||i>=samples.length)return 0;
            double fade=Math.min(1,Math.min(seconds,(samples.length-i)/(double)RATE)/.03);
            return samples[i]*fade;
        }
    }
    static final class Listener {
        final double time,fire,forest,water,fall,stepAt;final int surface;final boolean active;
        Listener(MountainWorld world){this(world,Double.NEGATIVE_INFINITY,0);}
        Listener(MountainWorld world,double stepAt,int surface){
            this.stepAt=stepAt;this.surface=surface;
            time=world.time;active=!world.paused&&!world.journey.summaryOpen&&world.combat.health>0;
            fire=fireGain(world.x,world.z);
            // Birds belong to the authored woodland, fading away during long journeys.
            forest=Math.max(0,1-MountainPlanet.distance(world.x,world.z,0,0)/180);
            water=ExpeditionBiome.waterGain(world.x,world.z);
            double d=MountainPlanet.distance(world.x,world.z,ExpeditionBiome.FALL_X,ExpeditionBiome.FALL_Z);
            fall=Math.pow(Math.max(0,1-d/25),2)*.5;
        }
    }
    final Sound wind,fire,bird;
    final Sound creek,waterfall;final Sound[] footsteps;
    private double previousDistance,previousTime,stepAt=Double.NEGATIVE_INFINITY;private long stride;private int surface;
    private volatile Listener listener;
    private volatile boolean closed;
    private Thread thread;
    MountainAmbience(MountainAssets assets)throws Exception{
        wind=Sound.load(assets,"forest-wind");fire=Sound.load(assets,"camp-fire");bird=Sound.load(assets,"forest-bird");
        creek=Sound.load(assets,"water-creek");waterfall=Sound.load(assets,"water-fall");
        String[] names={"grass","mud","sand","wood","stone"};footsteps=new Sound[names.length];
        for(int i=0;i<names.length;i++)footsteps[i]=Sound.load(assets,"step-"+names[i]);
    }
    static double fireGain(double x,double z){double d=MountainPlanet.distance(x,z,MountainCamp.FIRE_X,MountainCamp.FIRE_Z);double t=Math.max(0,1-d/24);return t*t*.65;}
    static int surface(MountainWorld world){
        if(ExpeditionBiome.bridge(world.x,world.z)&&world.y>=ExpeditionBiome.bridgeFloor(world.x,world.z)-.1)return 3;
        if(Math.hypot(world.x-ExpeditionBiome.RUIN_X,world.z-ExpeditionBiome.RUIN_Z)<8)return 4;
        int material=ExpeditionBiome.material(world.x,world.z);
        return material==3?2:material==4||material==5||material==1?1:0;
    }
    void update(MountainWorld world){
        if(world.time<previousTime||world.distance<previousDistance){stride=(long)(world.distance/1.1);stepAt=Double.NEGATIVE_INFINITY;}
        long next=(long)(world.distance/1.1);
        if(next!=stride&&world.moving&&world.grounded&&!world.boat.active&&!world.swimming()&&!world.climbing&&!world.gliding&&!world.paused){stepAt=world.time;surface=surface(world);}
        stride=next;previousTime=world.time;previousDistance=world.distance;listener=new Listener(world,stepAt,surface);
    }
    short mix(double seconds,Listener state){
        if(state==null||!state.active)return 0;
        double call=((seconds-10)%23+23)%23;
        double value=wind.loop(seconds)*.18+fire.loop(seconds)*state.fire+bird.once(call)*state.forest*.28
                +creek.loop(seconds)*state.water+waterfall.loop(seconds)*state.fall;
        if(Double.isFinite(state.stepAt))value+=footsteps[state.surface].once(seconds-state.stepAt)*.35;
        return (short)Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,Math.round(value)));
    }
    void start(){
        if(thread!=null||closed||Boolean.getBoolean("framework.windward.disableAudio"))return;
        thread=new Thread(()->{
            SourceDataLine line=null;
            try{
                line=AudioSystem.getSourceDataLine(FORMAT);line.open(FORMAT,4096);line.start();
                byte[] bytes=new byte[1024];double cursor=0;boolean wasActive=false;
                while(!closed&&!Thread.currentThread().isInterrupted()){
                    Listener state=listener;boolean active=state!=null&&state.active;
                    if(active!=wasActive){line.flush();wasActive=active;}
                    if(state!=null&&(!active||Math.abs(cursor-state.time)>.15))cursor=state.time;
                    for(int i=0;i<bytes.length;i+=2){short sample=mix(cursor,state);bytes[i]=(byte)sample;bytes[i+1]=(byte)(sample>>8);if(active)cursor+=1./RATE;}
                    int offset=0;
                    while(offset<bytes.length&&!closed){int written=line.write(bytes,offset,bytes.length-offset);if(written<=0)break;offset+=written;}
                }
            }catch(Exception unavailable){if(!closed)System.err.println("Windward ambient audio unavailable: "+unavailable.getMessage());}
            finally{
                // PulseAudio's close waits internally; never carry an interrupt into its cleanup.
                Thread.interrupted();
                if(line!=null){
                    try{line.stop();}finally{try{line.flush();}finally{line.close();}}
                }
            }
        },"windward-audio");thread.setDaemon(true);thread.start();
    }
    // Short writes bound normal shutdown latency; interrupting PulseAudio can break line.close().
    @Override public void close(){closed=true;}
}
