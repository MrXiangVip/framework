package com.packages.windward;

/** Shared placement and collision data for the authored camp, in spherical chart metres. */
final class MountainCamp {
    static final double FIRE_X=-3,FIRE_Z=14;
    static final class Prop {
        final String model;final double x,z,height,angle,radius,lift;
        Prop(String model,double x,double z,double height,double angle,double radius,double lift){
            this.model=model;this.x=x;this.z=z;this.height=height;this.angle=angle;this.radius=radius;this.lift=lift;
        }
    }
    static final Prop[] PROPS={
        new Prop("camp-cart",-13,7,1.35,25,1.15,0),
        new Prop("camp-box",-9.5,16, .75,12,.55,0),
        new Prop("camp-box",-8.4,16.2,.55,-15,.42,0),
        new Prop("camp-log",-13,12,.32,10,.85,0),
        new Prop("camp-log",-13,12.45,.32,10,.85,0),
        new Prop("camp-log",-13,12.22,.32,10,.85,.28),
        new Prop("camp-fire",FIRE_X,FIRE_Z,.45,0,.65,0),
    };
    static void addSolids(java.util.List<MountainWorld.Obstacle> props){
        props.add(new MountainWorld.Obstacle(-13,7,1.15,1.35));
        props.add(new MountainWorld.Obstacle(-9.5,16,.55,.75));
        props.add(new MountainWorld.Obstacle(-8.4,16.2,.42,.55));
        props.add(new MountainWorld.Obstacle(-13,12.22,1.0,.65));
        props.add(new MountainWorld.Obstacle(FIRE_X,FIRE_Z,.65,.6));
    }
}
