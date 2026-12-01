package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.IOException;

/** Immutable authoritative pose packet, and a render-thread-owned interpolation proxy. */
final class PlanetPlayer {
    final String id,name;final double[] v;MountainWorld display;private boolean initialized;
    PlanetPlayer(String encoded)throws IOException{String[] f=PlanetLink.unpack(encoded);if(f.length!=26)throw new IOException("人物状态版本不匹配");id=java.util.UUID.fromString(f[0]).toString();name=f[1];if(name.length()>64)throw new IOException("昵称过长");v=new double[24];for(int i=0;i<v.length;i++)v[i]=PlanetWire.number(f[i+2]);if((v[22]!=0&&v[22]!=1)||v[23]<-3.01||v[23]>13.01)throw new IOException("航行状态无效");if(Math.abs(v[0])>Math.PI*1000||Math.abs(v[1])>Math.PI*500||Math.abs(v[2])>10000)throw new IOException("人物坐标无效");}
    static String capture(String id,String name,MountainWorld w){
        return PlanetLink.pack(id,name,s(w.x),s(w.z),s(w.y),s(w.visualFacing),s(w.gait),s(w.locomotion),s(w.runBlend),s(w.airBlend),s(w.landing),s(w.vy),w.climbing?"1":"0",w.gliding?"1":"0",s(w.swimBlend),s(w.swimPhase),w.grounded?"1":"0",s(w.stamina),s(w.time),s(w.combat.attackTime),s(w.combat.dodgeTime),w.puzzle.pushing?"1":"0",s(w.facing),s(w.distance),w.boat.active?"1":"0",s(w.boat.speed));
    }
    private static String s(double d){return Double.toString(d);}
    void advance(double dt){if(display==null){display=new MountainWorld();display.visitor=true;}apply(display,true,dt);}
    void target(PlanetPlayer other){System.arraycopy(other.v,0,v,0,v.length);}
    void apply(MountainWorld w,boolean interpolate,double dt){
        double amount=interpolate&&initialized?1-Math.exp(-12*dt):1;
        if(MountainPlanet.distance(w.x,w.z,v[0],v[1])>20)amount=1;
        // Spherical interpolation avoids crossing the long way at the longitude seam.
        MountainPlanet.Vec direction=MountainPlanet.normal(w.x,w.z).mul(1-amount).add(MountainPlanet.normal(v[0],v[1]).mul(amount));
        if(direction.length()>1e-6){w.x=MountainPlanet.longitude(direction);w.z=MountainPlanet.latitude(direction);}else{w.x=v[0];w.z=v[1];}
        w.y+=(v[2]-w.y)*amount;w.visualFacing+=Math.atan2(Math.sin(v[3]-w.visualFacing),Math.cos(v[3]-w.visualFacing))*amount;
        w.gait=v[4];w.locomotion=v[5];w.runBlend=v[6];w.airBlend=v[7];w.landing=v[8];w.vy=v[9];w.climbing=v[10]!=0;w.gliding=v[11]!=0;w.swimBlend=v[12];w.swimPhase=v[13];w.grounded=v[14]!=0;w.stamina=v[15];w.time=v[16];w.combat.attackTime=v[17];w.combat.dodgeTime=v[18];w.puzzle.pushing=v[19]!=0;w.facing=v[20];w.distance=v[21];w.boat.active=v[22]!=0;w.boat.speed=v[23];initialized=true;
    }
}
