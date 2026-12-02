package com.packages.windward;

import java.util.*;

/** Bounded, seeded night wildlife. Positions and pulses depend only on simulation time. */
final class MountainFireflies {
    static final int MAX_ACTIVE=96;
    static final class Spawn {
        final double x,z,phase;
        Spawn(double x,double z,double phase){this.x=x;this.z=z;this.phase=phase;}
    }
    static final class Sample {
        final MountainPlanet.Vec position;
        final double brightness;
        Sample(MountainPlanet.Vec position,double brightness){this.position=position;this.brightness=brightness;}
    }
    private List<Spawn> active=Collections.emptyList();
    List<Spawn> active(){return active;}
    static boolean habitat(double x,double z){
        MountainPlanet.Vec n=MountainPlanet.normal(x,z);
        double h=MountainWorld.ground(x,z);
        return !PolarBiome.barren(n)&&h>MountainPlanet.WATER+.3&&h<35;
    }
    void update(Set<PlanetTerrain.Tile> tiles,double x,double z){
        List<Spawn> result=new ArrayList<>();
        // Authored groves make the first night readable along the existing paths.
        double[][] groves={{3,8},{-5,2},{-15,18},{-28,24},{3,-4},{-12,-19},
                {ExpeditionBiome.RUIN_X,ExpeditionBiome.RUIN_Z},
                {ExpeditionBiome.BRIDGE_X-5,ExpeditionBiome.BRIDGE_Z+4}};
        Random random=new Random(MountainPlanet.seed^0x46495245464c59L);
        for(double[] grove:groves)for(int i=0;i<8;i++){
            MountainPlanet.Move p=MountainPlanet.advance(grove[0],grove[1],
                    (random.nextDouble()-.5)*9,(random.nextDouble()-.5)*9);
            add(result,p.x,p.z,random.nextDouble()*Math.PI*2,x,z);
        }
        for(PlanetTerrain.Tile tile:tiles)if(tile.level==PlanetTerrain.DEPTH){
            random=new Random(MountainPlanet.seed+tile.hashCode()*7919L+0x474c4f57L);
            MountainPlanet.Vec n=PlanetTerrain.direction(tile.face,tile.u()+tile.size()/2,tile.v()+tile.size()/2);
            if(MountainPlanet.moisture(n)<.3||random.nextDouble()>.55)continue;
            for(int i=0;i<5;i++){
                n=PlanetTerrain.direction(tile.face,tile.u()+random.nextDouble()*tile.size(),
                        tile.v()+random.nextDouble()*tile.size());
                add(result,MountainPlanet.longitude(n),MountainPlanet.latitude(n),random.nextDouble()*Math.PI*2,x,z);
            }
        }
        result.sort(Comparator.comparingDouble(s->MountainPlanet.distance(x,z,s.x,s.z)));
        if(result.size()>MAX_ACTIVE)result=new ArrayList<>(result.subList(0,MAX_ACTIVE));
        active=Collections.unmodifiableList(result);
    }
    private static void add(List<Spawn> result,double x,double z,double phase,double px,double pz){
        if(MountainPlanet.distance(x,z,px,pz)<65&&habitat(x,z))result.add(new Spawn(x,z,phase));
    }
    static Sample sample(Spawn spawn,double time){
        double angle=time*.45+spawn.phase;
        MountainPlanet.Move p=MountainPlanet.advance(spawn.x,spawn.z,
                Math.cos(angle)*1.4,Math.sin(angle*.73+spawn.phase)*1.2);
        double h=MountainWorld.ground(p.x,p.z);
        double y=Math.max(h,MountainPlanet.WATER)+1.1+.45*Math.sin(time*1.4+spawn.phase);
        double night=1-DayNight.daylight(DayNight.elevation(time,p.x,p.z));
        double pulse=.55+.45*Math.pow(.5+.5*Math.sin(time*2.1+spawn.phase),2);
        return new Sample(MountainPlanet.position(p.x,y,p.z),habitat(p.x,p.z)?night*pulse:0);
    }
}
