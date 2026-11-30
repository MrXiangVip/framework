package com.packages.windward;

import java.util.*;

/** Authored woodland hamlet; geometry, paths and residents share the same coordinates. */
final class MountainVillage {
    static final double X=-32,Z=27;
    static final class Prop {
        final String model;final double x,z,height,angle,radius,lift;
        Prop(String model,double x,double z,double height,double angle,double radius){this(model,x,z,height,angle,radius,0);}
        Prop(String model,double x,double z,double height,double angle,double radius,double lift){this.model=model;this.x=x;this.z=z;this.height=height;this.angle=angle;this.radius=radius;this.lift=lift;}
    }
    static final List<Prop> PROPS=new ArrayList<>();
    static {
        PROPS.add(new Prop("village-cabin",-41,21,4.2,90,4));
        PROPS.add(new Prop("village-cabin",-41,35,4.6,90,4.3));
        PROPS.add(new Prop("village-well",-31,25,2.5,20,.9));
        PROPS.add(new Prop("camp-box",-28,33,.75,10,.55));
        PROPS.add(new Prop("camp-box",-29.2,33.5,.55,-15,.42));
        PROPS.add(new Prop("camp-log",-36,24,.32,0,.85));
        PROPS.add(new Prop("camp-log",-36,24.45,.32,0,.85));
        PROPS.add(new Prop("camp-log",-36,24.22,.32,0,.85,.28));
        for(int row=0;row<2;row++)for(int col=0;col<2;col++)PROPS.add(new Prop("fruit",-23+col*4,16+row*5,4.5,17+row*51+col*29,0));
        for(double x=-24;x<=-18;x+=2){PROPS.add(new Prop("village-fence",x,13,1.05,0,.95));PROPS.add(new Prop("village-fence",x,24,1.05,0,.95));}
        for(double z=14;z<=22;z+=2){
            PROPS.add(new Prop("village-fence",-16,z,1.05,90,.95));
            if(z<18||z>20)PROPS.add(new Prop("village-fence",-26,z,1.05,90,.95));
        }
    }
    static final double MILL_X=-25,MILL_Z=36,MILL_HEIGHT=10;
    static final double[][] ROAD={{-3,17},{-14,26},{-27,28},{-36,28}};
    static double segmentDistance(double x,double z,double ax,double az,double bx,double bz){
        double dx=bx-ax,dz=bz-az,t=MountainCamera.clamp(((x-ax)*dx+(z-az)*dz)/(dx*dx+dz*dz),0,1);
        return Math.hypot(x-ax-dx*t,z-az-dz*t);
    }
    static boolean path(double x,double z){
        for(int i=1;i<ROAD.length;i++)if(segmentDistance(x,z,ROAD[i-1][0],ROAD[i-1][1],ROAD[i][0],ROAD[i][1])<1.3)return true;
        return segmentDistance(x,z,-34,21,-34,35)<1.1||segmentDistance(x,z,-34,30,-25,34)<1.1||segmentDistance(x,z,-27,19,-16,19)<.8;
    }
    static boolean clearing(double x,double z){
        if(Math.hypot(x-X,z-Z)<24)return true;
        for(int i=1;i<ROAD.length;i++)if(segmentDistance(x,z,ROAD[i-1][0],ROAD[i-1][1],ROAD[i][0],ROAD[i][1])<4)return true;
        return false;
    }
    static double level(double x,double z,double raw){
        double blend=MountainCamera.clamp((24-Math.hypot(x-X,z-Z))/6,0,1);blend=blend*blend*(3-2*blend);
        double pad=.9*Math.sin(X*.075)*Math.cos(Z*.065);
        return raw*(1-blend)+pad*blend;
    }
    static void addSolids(List<MountainWorld.Obstacle> solids){
        for(Prop p:PROPS){
            if(p.lift>0)continue;
            solids.add(new MountainWorld.Obstacle(p.x,p.z,p.model.equals("fruit")?.4:p.radius,p.height));
        }
        solids.add(new MountainWorld.Obstacle(MILL_X,MILL_Z,2.4,7));
    }
    static final class Carrier {
        final double x,z,heading,animationTime;final boolean moving;
        Carrier(double x,double z,double heading,double animationTime,boolean moving){this.x=x;this.z=z;this.heading=heading;this.animationTime=animationTime;this.moving=moving;}
    }
    static final double AX=-36,AZ=27,BX=-30,BZ=31;
    static final double TRAVEL=Math.hypot(BX-AX,BZ-AZ)/.9,WAIT=2.5,PERIOD=2*(TRAVEL+WAIT);
    static Carrier carrier(double seconds){
        double phase=((seconds%PERIOD)+PERIOD)%PERIOD;
        boolean returning=phase>=TRAVEL+WAIT;
        double leg=returning?phase-TRAVEL-WAIT:phase;
        boolean moving=leg>=WAIT;
        double t=moving?Math.min(1,(leg-WAIT)/TRAVEL):0;
        double u=returning?1-t:t;
        return new Carrier(AX+(BX-AX)*u,AZ+(BZ-AZ)*u,Math.atan2(BX-AX,BZ-AZ)+(returning?Math.PI:0),moving?leg-WAIT:leg,moving);
    }
    static boolean carrierBlocks(double x,double z,double feet,double radius,double time){
        Carrier c=carrier(time);
        return MountainPlanet.distance(x,z,c.x,c.z)<.4+radius&&feet<MountainWorld.ground(c.x,c.z)+CampWorker.HEIGHT;
    }
}
