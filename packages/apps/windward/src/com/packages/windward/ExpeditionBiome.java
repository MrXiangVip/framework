package com.packages.windward;

/** Shared habitat rules for geometry, surface materials, sound and scene placement. */
final class ExpeditionBiome {
    static final double BRIDGE_X=80,BRIDGE_Z=-60,BRIDGE_HEIGHT=2,BRIDGE_BASE=MountainPlanet.WATER+.8;
    static final double FALL_X=64,FALL_Z=-58.5,FALL_HEIGHT=4.4;
    static final double RUIN_X=52,RUIN_Z=-38;
    static double smooth(double t){t=MountainCamera.clamp(t,0,1);return t*t*(3-2*t);}
    static double inletHeight(double x,double z,double original){
        double d=Math.hypot(x-BRIDGE_X,z-BRIDGE_Z);
        if(d>=34)return original;
        double bank=smooth((34-d)/18),level=MountainPlanet.WATER+1;
        double h=original*(1-bank)+level*bank;
        double channelZ=BRIDGE_Z+Math.sin((x-BRIDGE_X)*.06);
        double across=smooth((4.5-Math.abs(z-channelZ))/2.4),along=smooth((25-Math.abs(x-BRIDGE_X))/7);
        return h*(1-across*along)+(MountainPlanet.WATER-1.2)*across*along;
    }
    static boolean tropical(double x,double z){return Math.abs(MountainPlanet.normal(x,z).z)<.6;}
    static boolean floating(String model){return model.equals("lilypad")||model.equals("lotus");}
    static double propBase(String model,double x,double z,double height){
        if(model.equals("lotus"))return MountainPlanet.WATER-height*.97;
        return model.equals("lilypad")?MountainPlanet.WATER+.02:MountainWorld.ground(x,z);
    }
    static int material(double x,double z){
        if(GrassGround.path(x,z))return 1;
        if(Math.hypot(x,z)<65)return 2;
        double h=MountainWorld.ground(x,z);
        if(h<MountainPlanet.WATER+.65)return 4;
        if(h<MountainPlanet.WATER+2.8)return 3;
        if(h<MountainPlanet.WATER+4.3&&MountainPlanet.moisture(MountainPlanet.normal(x,z))>.5)return 5;
        return h>28||Math.abs(MountainPlanet.normal(x,z).z)>.8?0:2;
    }
    static boolean bridge(double x,double z){return Math.abs(x-BRIDGE_X)<1.35&&Math.abs(z-BRIDGE_Z)<6.6;}
    static double bridgeFloor(double x,double z){
        if(Math.abs(x-BRIDGE_X)>=1.35||Math.abs(z-BRIDGE_Z)>=7.6)return Double.NEGATIVE_INFINITY;
        double offset=MountainCamera.clamp(z-BRIDGE_Z,-6.6,6.6),t=(offset+.3)/6.6;
        // Smooth support through the imported bridge's individual plank gaps.
        double deck=BRIDGE_BASE+.37+.69*(1-t*t)-.007*offset;
        if(Math.abs(z-BRIDGE_Z)<=6.6)return deck;
        double blend=smooth(7.6-Math.abs(z-BRIDGE_Z));
        return MountainWorld.ground(x,z)*(1-blend)+deck*blend;
    }
    static boolean clearing(double x,double z){
        return Math.hypot(x-BRIDGE_X,z-BRIDGE_Z)<9||Math.hypot(x-FALL_X,z-FALL_Z)<5||Math.hypot(x-RUIN_X,z-RUIN_Z)<9;
    }
    static void addSolids(java.util.List<MountainWorld.Obstacle> props){
        for(double offset:new double[]{-2.2,2,6.2})props.add(new MountainWorld.Obstacle(RUIN_X+offset,RUIN_Z,.45,4.6));
        props.add(new MountainWorld.Obstacle(RUIN_X+6,RUIN_Z-6,.6,2.3));
        props.add(new MountainWorld.Obstacle(FALL_X-1.8,FALL_Z-2.4,3.2,5.7));
    }
    static java.util.List<PlanetTerrain.Prop> lakeProps(){
        java.util.List<PlanetTerrain.Prop> props=new java.util.ArrayList<>();
        for(int i=0;i<12;i++){
            double a=.37+i*Math.PI/6;MountainPlanet.Move wet=null;
            for(int radius=20;radius<=170;radius+=3){
                MountainPlanet.Move p=MountainPlanet.advance(150,-130,Math.cos(a)*radius,Math.sin(a)*radius);
                double h=MountainWorld.ground(p.x,p.z);
                if(h<MountainPlanet.WATER-.3&&h>MountainPlanet.WATER-2)wet=p;
                if(h>MountainPlanet.WATER+.7&&h<MountainPlanet.WATER+2.7&&radius>35){
                    if(!clearing(p.x,p.z)){
                        props.add(new PlanetTerrain.Prop(p.x,p.z,.36,5.5+i%3,i%2==0?"palm-coconut":"palm-fan",i*47));
                        if(i%3==0)props.add(new PlanetTerrain.Prop(p.x+2,p.z+2,.8,1.5,"coast-rock",i*31));
                        if(wet!=null&&i%2==0)props.add(new PlanetTerrain.Prop(wet.x,wet.z,0,.6,"lotus",i*43));
                    }
                    break;
                }
            }
        }
        return props;
    }
    static double waterGain(double x,double z){
        double ground=MountainWorld.ground(x,z),value=0;
        if(ground<MountainPlanet.WATER+3.5)value=.26;
        // Fade lake sound before the bank is reached, rather than abruptly switching at water level.
        for(int i=0;i<4;i++){
            MountainPlanet.Move p=MountainPlanet.advance(x,z,Math.cos(i*Math.PI/2)*8,Math.sin(i*Math.PI/2)*8);
            if(MountainWorld.ground(p.x,p.z)<MountainPlanet.WATER)value=Math.max(value,.18);
        }
        return value;
    }
}
