package com.packages.windward;
import java.io.File;
import javax.imageio.ImageIO;
public final class CampWorkerTest {
    public static void main(String[] args)throws Exception{
        CampWorker worker=new CampWorker(new MountainAssets(CampWorkerTest.class.getClassLoader()));
        if(worker.rig.boneCount==0||worker.tracks.isEmpty())throw new AssertionError("Worker must have real animation and skinning");
        double[][] a=worker.pose(0),b=worker.pose(.3),loop=worker.pose(worker.duration/worker.ticks);
        double delta=0;
        for(int i=0;i<a.length;i++)for(int j=0;j<16;j++){
            if(!Double.isFinite(b[i][j]))throw new AssertionError("Nonfinite worker transform");
            delta+=Math.abs(a[i][j]-b[i][j]);
            if(Math.abs(a[i][j]-loop[i][j])>1e-6)throw new AssertionError("Work loop must repeat");
        }
        if(delta<.01)throw new AssertionError("Work clip must move the skeleton");
        // Root conversion must preserve an upright body and planted feet (FBX pre-rotations).
        for(double t:new double[]{0,.3,.6}){
            double[][] pose=worker.pose(t);
            int head=worker.rig.nodeIds.get("Bip001 Head"),foot=worker.rig.nodeIds.get("Bip001 L Foot");
            double scale=CampWorker.HEIGHT/worker.rig.height();
            if((pose[head][7]-pose[foot][7])*scale<1)throw new AssertionError("Worker must stand upright");
            if(Math.abs(pose[foot][7]-a[foot][7])*scale>.01)throw new AssertionError("Working feet must stay planted");
        }
        MountainWorld solid=new MountainWorld();solid.y=MountainWorld.ground(CampWorker.X,CampWorker.Z);
        if(!solid.blocked(CampWorker.X,CampWorker.Z))throw new AssertionError("Player must not walk through worker");
        double maxShift=0;
        for(TravellerRig.Mesh mesh:worker.rig.meshes){float[] first=new float[mesh.vertices.length],next=first.clone();worker.rig.skin(mesh,a,first);worker.rig.skin(mesh,b,next);
            for(int i=0;i<first.length;i++){if(!Float.isFinite(next[i]))throw new AssertionError("Nonfinite skinned vertex");maxShift=Math.max(maxShift,Math.abs(first[i]-next[i]));}}
        if(maxShift<.01)throw new AssertionError("Animation must deform visible mesh");
        System.out.println("PASS: worker skeleton, animated mesh, finite transforms and looping; height="+worker.rig.height()+" delta="+maxShift);
        if(args.length>0){MountainWorld w=new MountainWorld();w.x=CampWorker.X;w.z=CampWorker.Z+3;w.y=MountainWorld.ground(w.x,w.z);MountainCamera camera=new MountainCamera();camera.yaw=.4;camera.distance=7;camera.pitch=.25;
            try(MountainRenderer renderer=new MountainRenderer()){renderer.open(w);for(int i=0;i<2;i++){w.time=i*.3;ImageIO.write(renderer.render(w,camera),"png",new File("out/windward-tests/camp-worker-"+i+".png"));}}
        }
    }
}
