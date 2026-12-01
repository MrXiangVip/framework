package com.packages.windward;

/** One simulation hour per solar day; equinox model without seasons or axial tilt. */
final class DayNight {
    static final double PERIOD=3600,START_HOUR=9;
    private DayNight() {}
    static double hour(double time,double x){
        double h=START_HOUR+(time%PERIOD)*24/PERIOD+x/MountainPlanet.CIRCUMFERENCE*24;
        return h-24*Math.floor(h/24);
    }
    static MountainPlanet.Vec sun(double time){
        double a=2*Math.PI*((time%PERIOD)/PERIOD+START_HOUR/24-.5);
        return new MountainPlanet.Vec(-Math.sin(a),Math.cos(a),0);
    }
    static double elevation(double time,double x,double z){return sun(time).dot(MountainPlanet.normal(x,z));}
    static double daylight(double elevation){return PolarBiome.smooth((elevation+.12)/.42);}
    static String clock(double time,double x){
        int minute=(int)Math.floor(hour(time,x)*60+1e-7)%1440;
        return String.format(java.util.Locale.ROOT,"%02d:%02d",minute/60,minute%60);
    }
    static float[] sky(double elevation){
        double day=daylight(elevation),dusk=(1-Math.abs(2*day-1))*.5;
        return new float[]{(float)(.025+.625*day+.28*dusk),(float)(.04+.79*day-.12*dusk),(float)(.09+.83*day-.18*dusk),1};
    }
}
