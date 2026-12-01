package com.packages.windward;

/** Three seeded continental masses and an ocean-connected bay beside the protected starting area. */
final class OceanBiome {
    static final String REVISION="ocean-1";
    private static final MountainPlanet.Vec HOME=MountainPlanet.normal(0,0),BAY=MountainPlanet.normal(1050,-240);
    private static long cachedSeed=Long.MIN_VALUE;
    private static MountainPlanet.Vec second,third;
    private OceanBiome() {}
    private static void centers(){
        if(second!=null&&cachedSeed==MountainPlanet.seed)return;
        long mixed=MountainPlanet.seed; mixed=(mixed^(mixed>>>30))*0xbf58476d1ce4e5b9L;
        mixed=(mixed^(mixed>>>27))*0x94d049bb133111ebL;mixed^=mixed>>>31;
        double phase=(mixed>>>11)*0x1.0p-53*Math.PI*2;
        second=MountainPlanet.normal((2.55+.1*Math.sin(phase))*1000,(-.20+.08*Math.cos(phase))*1000);
        third=MountainPlanet.normal((-2.45+.06*Math.cos(phase))*1000,(.25+.05*Math.sin(phase))*1000);
        cachedSeed=MountainPlanet.seed;
    }
    static double field(MountainPlanet.Vec n){
        centers();
        double f=Math.max(n.dot(HOME)-Math.cos(1.35),Math.max(n.dot(second)-Math.cos(1.05),n.dot(third)-Math.cos(.85)));
        double bayDistance=n.sub(BAY).length()*MountainPlanet.RADIUS;
        // This bay cuts into the home continent and opens directly into the main ocean.
        f=Math.min(f,(bayDistance-820)/500);
        // A circumpolar ocean belt keeps Antarctica separate from the other continents.
        f=Math.min(f,.8-1.2*PolarBiome.smooth((Math.abs(n.z)-.80)/.11));
        double phase=(MountainPlanet.seed&0xffff)*.000095873799;
        return f+.012*Math.sin(n.x*29+n.y*17+phase)*Math.cos(n.z*23-n.y*11);
    }
    static double height(MountainPlanet.Vec n,double original){
        double distance=n.sub(HOME).length()*MountainPlanet.RADIUS;
        double blend=PolarBiome.smooth((distance-260)/120);if(blend==0)return original;
        double f=field(n),phase=(MountainPlanet.seed&0xffff)*.000095873799;
        double ridge=Math.pow(Math.max(0,Math.sin(n.x*17-n.z*11+n.y*5+phase)),2);
        // Keep inland plains low enough for forests; ocean basins can be much deeper.
        double continental=f<0?65*Math.tanh(f*3):18*Math.tanh(f*4);
        double h=MountainPlanet.WATER+continental+20*ridge*PolarBiome.smooth(f/.15);
        // Sparse near-shore islands rise out of the continental shelf, not arbitrary deep ocean.
        double shelf=PolarBiome.smooth((-f-.02)/.06)*(1-PolarBiome.smooth((-f-.25)/.08));
        double wave=Math.sin(n.x*79+n.y*41+phase)*Math.cos(n.z*67-n.y*33);
        double island=-15+26*PolarBiome.smooth((wave-.65)/.30);
        h=Math.max(h,h+(island-h)*shelf);
        return original*(1-blend)+h*blend;
    }
    static boolean ocean(double x,double z){return MountainPlanet.distance(0,0,x,z)>280;}
}
