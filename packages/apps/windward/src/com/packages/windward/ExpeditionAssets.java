package com.packages.windward;

/** Portable FBX/PNG selection from Grasslands and Caribbean, independent of Unity scripts. */
final class ExpeditionAssets {
    static final String[] MODELS={"meadow-tuft","meadow-tall","meadow-bush","meadow-bloom","lotus",
        "ruin-arch","ruin-column","ruin-shrine","cache-chest","wood-bridge","waterfall",
        "palm-coconut","palm-fan","coast-fern","coast-rock","coast-bird"};
    static boolean owns(String name){for(String n:MODELS)if(n.equals(name))return true;return false;}
    static String texture(String name,MountainAssets.Part part){
        if(name.equals("palm-coconut"))return part.material.toLowerCase(java.util.Locale.ROOT).contains("bark")?"palm-trunk":"palm-coconut";
        if(name.equals("coast-fern"))return part.material.toLowerCase(java.util.Locale.ROOT).contains("bark")?"fern-trunk":"coast-fern";
        if(name.equals("coast-bird"))return "bird-wings";
        if(name.equals("waterfall"))return "water-normal";
        return name;
    }
}
