package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Owner saves are separate from visiting worlds; a guest can never select the save target. */
final class PlanetSave {
    final String owner,id;final long seed;final Path path;
    PlanetSave(Path root,String owner){this.owner=UUID.fromString(owner).toString();id=PlanetLink.planet(owner);seed=PlanetLink.seed(owner);path=root.resolve("planets").resolve(this.owner).resolve("world.properties");}
    void load(MountainWorld w)throws IOException{
        MountainPlanet.seed=seed;w.terrain.clear();w.reset();w.visitor=false;
        if(!Files.exists(path))return;Properties p=new Properties();try(InputStream in=Files.newInputStream(path)){p.load(in);}
        if(!id.equals(p.getProperty("planet"))||!PlanetLink.VERSION.equals(p.getProperty("version")))throw new IOException("星球存档版本不匹配");
        double x=PlanetWire.number(p.getProperty("x","0")),z=PlanetWire.number(p.getProperty("z","12"));
        if(Math.abs(x)>Math.PI*MountainPlanet.RADIUS||Math.abs(z)>Math.PI/2*MountainPlanet.RADIUS)throw new IOException("存档坐标超出星球");
        w.x=x;w.z=z;w.puzzle.stoneZ=MountainCamera.clamp(PlanetWire.number(p.getProperty("stoneZ","-19")),-29,-19);w.puzzle.powered=Boolean.parseBoolean(p.getProperty("powered"));
        w.time=Math.max(0,PlanetWire.number(p.getProperty("time","0")));w.facing=w.visualFacing=PlanetWire.number(p.getProperty("facing","0"));w.y=w.floor();
        w.journey.stage=(int)MountainCamera.clamp(PlanetWire.number(p.getProperty("stage","1")),1,MountainJourney.ROUTE.length);
        w.journey.runeRead=Boolean.parseBoolean(p.getProperty("runeRead"));w.journey.summit=Boolean.parseBoolean(p.getProperty("summit"));w.journey.treasure=Boolean.parseBoolean(p.getProperty("treasure"));w.journey.complete=Boolean.parseBoolean(p.getProperty("complete"));w.journey.villageFound=Boolean.parseBoolean(p.getProperty("villageFound"));
        w.boat.active=Boolean.parseBoolean(p.getProperty("boating"))&&MountainBoat.navigable(w,w.x,w.z,w.facing);w.y=w.floor();
        w.combat.enemyHealth=(int)MountainCamera.clamp(PlanetWire.number(p.getProperty("enemyHealth","3")),0,3);if(w.combat.enemyHealth==0)w.combat.state=MountainCombat.State.DEFEATED;
    }
    void save(MountainWorld w)throws IOException{
        if(w.visitor)throw new IOException("访客不能写入星球存档");Properties p=new Properties();p.setProperty("planet",id);p.setProperty("version",PlanetLink.VERSION);p.setProperty("seed",Long.toString(seed));
        p.setProperty("x",Double.toString(w.x));p.setProperty("z",Double.toString(w.z));p.setProperty("time",Double.toString(w.time));p.setProperty("facing",Double.toString(w.visualFacing));
        p.setProperty("boating",Boolean.toString(w.boat.active));
        p.setProperty("stoneZ",Double.toString(w.puzzle.stoneZ));p.setProperty("powered",Boolean.toString(w.puzzle.powered));p.setProperty("stage",Integer.toString(w.journey.stage));p.setProperty("enemyHealth",Integer.toString(w.combat.enemyHealth));
        p.setProperty("runeRead",Boolean.toString(w.journey.runeRead));p.setProperty("summit",Boolean.toString(w.journey.summit));p.setProperty("treasure",Boolean.toString(w.journey.treasure));p.setProperty("complete",Boolean.toString(w.journey.complete));p.setProperty("villageFound",Boolean.toString(w.journey.villageFound));PlanetLink.atomicProperties(path,p);
    }
}
