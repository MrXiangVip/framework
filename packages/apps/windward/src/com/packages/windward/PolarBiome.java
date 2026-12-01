package com.packages.windward;

/** Static polar geography, sampled in 3D so poles and cube-face seams stay continuous. */
final class PolarBiome {
    private PolarBiome() {}
    static double smooth(double t){t=MountainCamera.clamp(t,0,1);return t*t*(3-2*t);}
    // Transition starts at 60 degrees, with a fully polar landscape by 70 degrees.
    static double coverage(MountainPlanet.Vec n){return smooth((Math.abs(n.z)-Math.sin(Math.PI/3))/(Math.sin(Math.toRadians(70))-Math.sin(Math.PI/3)));}
    static boolean barren(MountainPlanet.Vec n){return Math.abs(n.z)>=Math.sin(Math.toRadians(65));}
    static double height(MountainPlanet.Vec n,double original){
        double blend=coverage(n);if(blend==0)return original;
        double phase=(MountainPlanet.seed&0xffff)*.000095873799;
        double polar;
        if(n.z>0){
            // Ocean floor punctuated by islands; a low central cap remains walkable.
            double islands=Math.sin(n.x*39+phase)*Math.cos(n.y*35-phase*.7);
            double island=smooth((islands-.35)/.4);
            double cap=smooth((n.z-.985)/.012);
            polar=-13+29*island;
            polar=polar*(1-cap)+(MountainPlanet.WATER+1.3+.35*Math.sin(n.x*58)*Math.cos(n.y*51))*cap;
        }else{
            // Broad raised continent, coastal shelf, then an inland ice dome with ridges.
            double inland=smooth((-n.z-.94)/.055);
            double ridge=Math.pow(Math.sin(n.x*27+phase)*Math.cos(n.y*31),2);
            polar=MountainPlanet.WATER+2+inland*(43+17*ridge);
        }
        return original*(1-blend)+polar*blend;
    }
    static String region(MountainPlanet.Vec n,double h){
        if(!barren(n))return null;
        if(n.z>0)return h<MountainPlanet.WATER?"北极冰海":n.z>.99?"北极中央冰盖":"北极雪岛";
        return -n.z>.97?"南极冰雪高原":"南极沿岸冰架";
    }
}
