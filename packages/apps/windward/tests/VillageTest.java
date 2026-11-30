package com.packages.windward;

import java.io.File;
import javax.imageio.ImageIO;

public final class VillageTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        MountainWorld w=new MountainWorld();
        MountainAssets assets=new MountainAssets(VillageTest.class.getClassLoader());
        MountainAssets.Model mill=assets.load("village-mill");
        check(mill.rotorPivot!=null&&mill.rotorPivot[1]>500,"Windmill uses original blade pivot");
        for(MountainVillage.Prop p:MountainVillage.PROPS){
            check(assets.load(p.model).triangles>0,"Village mesh loads: "+p.model);
            if(p.lift==0){w.y=MountainWorld.ground(p.x,p.z);check(w.blocked(p.x,p.z),"Village prop collision: "+p.model);}
        }
        for(int i=0;i<120;i++){
            double t=MountainVillage.PERIOD*i/120;
            MountainVillage.Carrier c=MountainVillage.carrier(t),loop=MountainVillage.carrier(t+MountainVillage.PERIOD);
            check(Math.hypot(c.x-loop.x,c.z-loop.z)<1e-8,"Carrier repeats route");
            for(MountainWorld.Obstacle p:w.props)check(Math.hypot(c.x-p.x,c.z-p.z)>p.r+.4,"Carrier clears static prop");
            for(MountainWorld.Obstacle p:w.trees)check(Math.hypot(c.x-p.x,c.z-p.z)>p.r+.4,"Carrier clears trees");
            check(MountainVillage.carrierBlocks(c.x,c.z,MountainWorld.ground(c.x,c.z),.36,t),"Carrier has moving collision");
        }
        w.reset();
        for(int point=0;point<MountainVillage.ROAD.length-1;point++){
            double tx=MountainVillage.ROAD[point][0],tz=MountainVillage.ROAD[point][1];
            for(int i=0;i<1600&&Math.hypot(w.x-tx,w.z-tz)>.2;i++){
                double dx=tx-w.x,dz=tz-w.z,length=Math.hypot(dx,dz);w.step(dx/length,-dz/length,false,0);
            }
            check(Math.hypot(w.x-tx,w.z-tz)<.2,"Camp-to-village path is walkable: "+point);
        }
        // The orchard has an opening wide enough to enter without crossing a fence.
        w.x=-26;w.z=19;w.y=MountainWorld.ground(w.x,w.z);
        check(!w.blocked(w.x,w.z),"Orchard entrance is passable");
        w.x=-32;w.z=27;w.y=MountainWorld.ground(w.x,w.z);w.grounded=true;w.journey.update(w);
        check(w.journey.villageFound,"Village discovery");
        w.x=-32.7;w.z=25;w.stamina=20;w.interact();check(w.stamina==100,"Well restores stamina");
        w.paused=true;w.stamina=20;w.interact();check(w.stamina==20,"Paused well cannot interact");
        double time=w.time;w.step(0,0,false,0);check(w.time==time,"Pause freezes resident timeline");
        w.reset();check(!w.journey.villageFound&&w.time==0,"Restart resets village discovery and residents");
        CampWorker worker=new CampWorker(assets);
        for(TravellerRig.Mesh mesh:worker.rig.meshes){
            int retained=CampWorker.carrierIndices(worker.rig,mesh).remaining();
            check(retained<mesh.indices.length&&retained>mesh.indices.length*.8,"Carrier hides axe while retaining body and wood");
        }
        for(String clip:new String[]{"models/worker-carry.fbx","models/worker-carry-idle.fbx"}){
            CampWorker carrier=new CampWorker(assets,worker.rig,clip);
            double[][] pose=carrier.pose(.3);
            int head=worker.rig.nodeIds.get("Bip001 Head"),foot=worker.rig.nodeIds.get("Bip001 L Foot");
            check((pose[head][7]-pose[foot][7])*CampWorker.HEIGHT/worker.rig.height()>1,"Carrier stays upright");
        }
        System.out.println("PASS: village assets, windmill pivot, resident route clearance/collision, orchard entrance, well and reset");
        if(args.length>0){
            w.x=-32;w.z=30;w.y=MountainWorld.ground(w.x,w.z);MountainCamera camera=new MountainCamera();
            camera.yaw=.3;camera.distance=20;camera.pitch=.7;
            try(MountainRenderer renderer=new MountainRenderer()){
                renderer.open(w);w.time=5;ImageIO.write(renderer.render(w,camera),"png",new File("out/windward-tests/village.png"));
                camera.distance=5;camera.pitch=.3;camera.yaw=-1.2;
                MountainVillage.Carrier c=MountainVillage.carrier(w.time);w.x=c.x+2;w.z=c.z+1;w.y=MountainWorld.ground(w.x,w.z);
                ImageIO.write(renderer.render(w,camera),"png",new File("out/windward-tests/village-carrier.png"));
                w.paused=true;
                java.awt.image.BufferedImage a=renderer.render(w,camera),b=renderer.render(w,camera);
                check(java.util.Arrays.equals(a.getRGB(0,0,a.getWidth(),a.getHeight(),null,0,a.getWidth()),b.getRGB(0,0,b.getWidth(),b.getHeight(),null,0,b.getWidth())),"Paused village is pixel stable");
            }
        }
    }
}
