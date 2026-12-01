package com.packages.windward;

/** Personal folding skiff. Uses the same authority, radial water level and chart transport as walking. */
final class MountainBoat {
    static final double DECK=MountainPlanet.WATER+.16;
    private static final double[][] HULL={{0,0},{0,1.6},{0,-1.4},{.7,0},{-.7,0}};
    boolean active;double speed;
    void reset(){active=false;speed=0;}
    static boolean navigable(MountainWorld w,double x,double z,double heading){
        // Hull footprint prevents the bow from crossing banks or polar ice before its centre does.
        for(double[] p:HULL){
            double east=p[0]*Math.cos(heading)+p[1]*Math.sin(heading),south=-p[0]*Math.sin(heading)+p[1]*Math.cos(heading);
            MountainPlanet.Move m=MountainPlanet.advance(x,z,east,south);
            if(MountainWorld.ground(m.x,m.z)>MountainPlanet.WATER-.8||Double.isFinite(ExpeditionBiome.bridgeFloor(m.x,m.z))||w.staticSolidAt(m.x,m.z,DECK))return false;
        }
        return true;
    }
    boolean interact(MountainWorld w){
        if(active){
            // Prefer a low, unobstructed bank. On the open sea folding the boat returns to swimming.
            double nx=w.x,nz=w.z;boolean found=false;
            for(int radius=1;radius<=4&&!found;radius++)for(int i=0;i<16;i++){
                double a=i*Math.PI/8;MountainPlanet.Move m=MountainPlanet.advance(w.x,w.z,Math.sin(a)*radius,Math.cos(a)*radius);
                double h=MountainWorld.ground(m.x,m.z);
                if(h>=MountainPlanet.WATER-.4&&h<=MountainPlanet.WATER+1.5&&!w.solidAt(m.x,m.z,h)){
                    nx=m.x;nz=m.z;w.headingTurn+=m.turn;w.facing+=m.turn;w.visualFacing+=m.turn;found=true;break;
                }
            }
            reset();w.x=nx;w.z=nz;w.y=w.floor();w.vy=0;w.grounded=true;w.moving=false;
            w.journey.tell(w,found?"已靠岸，折叠艇已收好。":"已收起折叠艇，再按 E 可重新下水。",4);return true;
        }
        if(!w.swimming())return false;
        if(!navigable(w,w.x,w.z,w.facing)){w.journey.tell(w,"这里太浅或离岸太近，请游到更开阔的水面再按 E。",4);return true;}
        active=true;speed=0;w.y=DECK;w.vy=0;w.grounded=true;w.climbing=w.gliding=false;
        w.combat.attackTime=w.combat.dodgeTime=-1;w.runBlend=w.swimBlend=w.airBlend=w.locomotion=0;
        w.journey.tell(w,"折叠艇已下水 · W/S 前进/倒退 · A/D 转向 · Shift 加速 · E 收起",6);return true;
    }
    void step(MountainWorld w,double horizontal,double forward,boolean sprint){
        double turn=-MountainCamera.clamp(horizontal,-1,1)*1.25*MountainWorld.STEP;
        double heading=w.facing+turn;
        if(navigable(w,w.x,w.z,heading))w.facing=heading;
        double target=MountainCamera.clamp(forward,-1,1)*(forward<0?3:sprint?13:9);
        speed+=(target-speed)*(1-Math.exp(-2.5*MountainWorld.STEP));
        double travel=speed*MountainWorld.STEP;
        MountainPlanet.Move next=MountainPlanet.advance(w.x,w.z,Math.sin(w.facing)*travel,Math.cos(w.facing)*travel);
        if(navigable(w,next.x,next.z,w.facing+next.turn)){
            w.x=next.x;w.z=next.z;w.facing+=next.turn;w.headingTurn+=next.turn;w.distance+=Math.abs(travel);
        }else speed=0;
        w.moving=Math.abs(speed)>.05;w.y=DECK;w.vy=0;w.grounded=true;w.visualFacing=w.facing;
        w.locomotion=w.runBlend=w.swimBlend=w.airBlend=w.landing=0;
        w.stamina=Math.min(100,w.stamina+25*MountainWorld.STEP);
        if(!w.visitor)w.combat.tick(w);
        w.journey.update(w);
    }
}
