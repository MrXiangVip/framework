package com.packages.windward;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Playable seas: global geography, shoreline-safe boats, persistence and multiplayer poses. */
public final class OceanTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static void near(double a,double b,double epsilon,String why){check(Math.abs(a-b)<=epsilon,why+": "+a+" / "+b);}
    static MountainWorld at(double x,double z){MountainWorld w=new MountainWorld();w.x=x;w.z=z;w.y=w.floor();return w;}
    static MountainWorld launch(){
        for(int x=340;x<=800;x+=5){MountainWorld w=at(x,-240);w.facing=w.visualFacing=Math.PI/2;
            if(w.swimming()&&MountainBoat.navigable(w,w.x,w.z,w.facing)){w.interact();check(w.boat.active,"Launch in deep coastal bay");return w;}}
        throw new AssertionError("Reachable bay supports boat launch");
    }
    static void geography(){
        for(long seed:new long[]{0,123456,987654321,Long.MIN_VALUE}){
            MountainPlanet.seed=seed;int rows=60,columns=120,land=0,deep=0,water=0,largest=0,continents=0;
            boolean[][] sea=new boolean[rows][columns],seen=new boolean[rows][columns];
            for(int j=0;j<rows;j++)for(int i=0;i<columns;i++){
                // Equal-area latitude sampling, not an overcount of the small polar caps.
                double z=Math.asin(-1+2*(j+.5)/rows)*1000,x=(-Math.PI+2*Math.PI*(i+.5)/columns)*1000;
                double h=MountainWorld.ground(x,z);
                if(h>=MountainPlanet.WATER)land++;else{sea[j][i]=true;water++;if(h<MountainPlanet.WATER-25)deep++;}
                check(Double.isFinite(h),"Finite sea floor across sphere");
            }
            for(int j=0;j<rows;j++)for(int i=0;i<columns;i++)if(sea[j][i]&&!seen[j][i]){
                ArrayDeque<Integer> q=new ArrayDeque<>();q.add(j*columns+i);seen[j][i]=true;int size=0;
                while(!q.isEmpty()){
                    int p=q.remove(),row=p/columns,col=p%columns;size++;
                    for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){int r=row+d[0],c=(col+d[1]+columns)%columns;
                        if(r>=0&&r<rows&&sea[r][c]&&!seen[r][c]){seen[r][c]=true;q.add(r*columns+c);}}
                }
                largest=Math.max(largest,size);
            }
            // Count substantial land components independently of small near-shore islands.
            for(boolean[] row:seen)Arrays.fill(row,false);
            for(int j=0;j<rows;j++)for(int i=0;i<columns;i++)if(!sea[j][i]&&!seen[j][i]){
                ArrayDeque<Integer> q=new ArrayDeque<>();q.add(j*columns+i);seen[j][i]=true;int size=0;
                while(!q.isEmpty()){
                    int p=q.remove(),r=p/columns,c=p%columns;size++;
                    for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){int rr=r+d[0],cc=(c+d[1]+columns)%columns;
                        if(rr>=0&&rr<rows&&!sea[rr][cc]&&!seen[rr][cc]){seen[rr][cc]=true;q.add(rr*columns+cc);}}
                }
                if(size>rows*columns*.02)continents++;
            }
            double fraction=(double)land/(rows*columns);
            System.out.println("Ocean seed="+seed+" land="+fraction+" largest sea="+largest+"/"+water+" deep="+deep+" continents="+continents);
            check(fraction>.58&&fraction<.73,"Land remains roughly 60-70 percent");
            check(continents>=2&&continents<=4,"Distinct substantial continents separated by sea");
            check(largest>water*.6&&deep>water*.3,"A connected major ocean includes substantial deep sea");
            near(MountainWorld.ground(Math.PI*1000,-300),MountainWorld.ground(-Math.PI*1000,-300),1e-8,"Ocean closes across dateline");
            check(MountainWorld.ground(0,12)>MountainPlanet.WATER,"Camp stays dry");
            check(MountainWorld.ground(175,-130)<MountainPlanet.WATER-8,"Existing lake preserved");
            MountainWorld boat=launch();check(boat.x<800,"Coastal launch reachable without crossing planet");
        }
        MountainPlanet.seed=0;
    }
    static void boats()throws Exception{
        MountainWorld w=launch();double x=w.x,z=w.z;
        near(w.y,MountainBoat.DECK,0,"Standing on boat deck");check(!w.swimming(),"Boating excludes swim pose");
        w.combat.attack(w);w.combat.dodge(w,1,0,0);w.jump();check(w.combat.attackTime<0&&w.combat.dodgeTime<0&&w.grounded,"No attack/dodge/jump on boat");
        for(int i=0;i<360;i++)w.step(0,1,false,0);
        check(MountainPlanet.distance(x,z,w.x,w.z)>18,"Boat moves faster than swimming after acceleration");
        check(w.boat.speed>8,"Boat reaches cruising speed");
        double heading=w.facing;for(int i=0;i<60;i++)w.step(1,0,false,0);
        check(Math.abs(w.facing-heading)>.5,"A/D steer independently of camera");
        x=w.x;z=w.z;double time=w.time;w.paused=true;for(int i=0;i<120;i++)w.step(0,1,true,0);
        near(w.x,x,0,"Pause freezes boat position");near(w.time,time,0,"Pause freezes boat clock");w.interact();check(w.boat.active,"Pause blocks disembark");w.paused=false;
        w.interact();check(!w.boat.active&&w.swimming(),"Fold offshore and return to swimming");w.interact();check(w.boat.active,"Can relaunch offshore");
        w=launch();w.facing=w.visualFacing=-Math.PI/2;
        for(int i=0;i<1800;i++){w.step(0,1,true,0);check(MountainBoat.navigable(w,w.x,w.z,w.facing),"Hull never crosses bank");}
        check(w.boat.speed<.01,"Boat stops against shore");
        double dockX=w.x,dockZ=w.z;w.interact();check(!w.boat.active,"E folds boat at shore");
        check(!w.swimming()&&MountainPlanet.distance(dockX,dockZ,w.x,w.z)<=4.1,"Find nearby walkable landing");
        w=launch();w.visitor=true;w.interact();check(!w.boat.active,"Guest may fold their personal boat");w.interact();check(w.boat.active,"Guest may launch without editing host world");
        String owner=UUID.randomUUID().toString();Path temp=Files.createTempDirectory("windward-ocean-save-");PlanetSave save=new PlanetSave(temp,owner);
        // Load account seed before selecting a navigable saved position.
        MountainPlanet.seed=save.seed;w=launch();w.visitor=false;w.time=2250;save.save(w);
        MountainWorld restored=new MountainWorld();save.load(restored);
        check(restored.boat.active&&restored.time==2250,"Save restores boat and night clock");near(restored.x,w.x,0,"Save restores sea position");near(restored.y,MountainBoat.DECK,0,"Load keeps traveller on deck");near(restored.boat.speed,0,0,"Load at rest, no unintended drift");
        w.boat.speed=7.5;PlanetPlayer pose=new PlanetPlayer(PlanetPlayer.capture(owner,"船长",w));MountainWorld remote=new MountainWorld();pose.apply(remote,false,0);
        check(remote.boat.active&&remote.boat.speed==7.5,"Network pose includes boat mode and speed");
        w.reset();check(!w.boat.active&&w.boat.speed==0,"Restart clears boating");
        try(java.util.stream.Stream<Path> paths=Files.walk(temp)){for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.delete(p);}
        MountainPlanet.seed=0;
        System.out.println("PASS: boat launch, throttle, steering, pause, shore collision, landing, folding, guest mode, save and network pose");
    }
    static void graphics()throws Exception{
        MountainPlanet.seed=0;MountainWorld w=at(450,-240);w.facing=w.visualFacing=Math.PI/2;w.interact();check(w.boat.active,"Graphics boat launch");
        try(MountainRenderer renderer=new MountainRenderer()){
            renderer.open(w);
            for(int i=0;i<3;i++){
                MountainCamera camera=new MountainCamera();camera.pitch=.45;camera.yaw=-1.1;camera.distance=12;
                w.time=i==1?2250:450;if(i==2){camera.globe=true;camera.globePitch=.35;camera.globeYaw=-.2;}
                BufferedImage image=renderer.render(w,camera);renderer.culling=false;BufferedImage full=renderer.render(w,camera);renderer.culling=true;
                check(Arrays.equals(((DataBufferInt)image.getRaster().getDataBuffer()).getData(),((DataBufferInt)full.getRaster().getDataBuffer()).getData()),"Ocean culling matches full render");
                ImageIO.write(image,"png",new File("out/windward-tests/"+new String[]{"ocean-boat","ocean-night","ocean-globe"}[i]+".png"));
                w.paused=true;int[] a=((DataBufferInt)renderer.render(w,camera).getRaster().getDataBuffer()).getData();
                int[] b=((DataBufferInt)renderer.render(w,camera).getRaster().getDataBuffer()).getData();check(Arrays.equals(a,b),"Paused ocean scene stable");w.paused=false;
            }
            check(org.lwjgl.opengl.GL11.glGetError()==0,"Boat and ocean render without GL errors");
        }
        System.out.println("PASS: ocean day/night, procedural boat, globe, culling and pause graphics");
    }
    public static void main(String[] args)throws Exception{geography();boats();if(Arrays.asList(args).contains("--graphics"))graphics();}
}
