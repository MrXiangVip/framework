package com.packages.windward;

import java.io.IOException;
import java.util.*;
import org.lwjgl.assimp.*;

/** A stationary camp resident playing the original FBX work loop, in simulation time. */
final class CampWorker {
    static final double X=-34,Z=22,HEIGHT=1.75,STUMP_X=-33.15,STUMP_Z=21.69;
    final TravellerRig rig;
    final TravellerRig animationRig=new TravellerRig();
    final List<Track> tracks=new ArrayList<>();
    final double duration,ticks;
    static final class Track {
        final int node;final double[] times;final double[][] values;final int offset;
        Track(int node,int offset,int count){this.node=node;this.offset=offset;times=new double[count];values=new double[count][];}
        void sample(double time,double[] pose){
            if(times.length==0)return;
            int hi=Arrays.binarySearch(times,time);
            if(hi<0)hi=-hi-1;
            hi=Math.min(hi,times.length-1);int lo=Math.max(0,hi-1);
            double t=times[hi]<=times[lo]?0:Math.max(0,Math.min(1,(time-times[lo])/(times[hi]-times[lo])));
            double[] a=values[lo],b=values[hi];double sign=1;
            if(offset==3){double dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];if(dot<0)sign=-1;}
            double length=0;
            for(int i=0;i<a.length;i++){double value=a[i]*(1-t)+b[i]*sign*t;pose[offset+i]=value;length+=value*value;}
            if(offset==3){length=Math.sqrt(length);for(int i=0;i<4;i++)pose[offset+i]/=length;}
        }
    }
    /** Hide disconnected rigid hand tools, retaining the connected hand/forearm and built-in wood. */
    static java.nio.IntBuffer carrierIndices(TravellerRig rig,TravellerRig.Mesh mesh){
        int count=mesh.vertices.length/8;int[] parent=new int[count];
        Map<String,Integer> positions=new HashMap<>();
        for(int i=0;i<count;i++){
            parent[i]=i;
            String key=Math.round(mesh.vertices[i*8]*10000)+","+Math.round(mesh.vertices[i*8+1]*10000)+","+Math.round(mesh.vertices[i*8+2]*10000);
            Integer other=positions.put(key,i);if(other!=null)parent[root(parent,i)]=root(parent,other);
        }
        for(int i=0;i<mesh.indices.length;i+=3){parent[root(parent,mesh.indices[i])]=root(parent,mesh.indices[i+1]);parent[root(parent,mesh.indices[i])]=root(parent,mesh.indices[i+2]);}
        boolean[] body=new boolean[count];
        for(int i=0;i<count;i++){
            if(mesh.bones[i].length==0)body[root(parent,i)]=true;
            for(int bone:mesh.bones[i])if(!rig.nodes.get(mesh.palette[bone].node).name.equals("Bip001 R Hand"))body[root(parent,i)]=true;
        }
        java.nio.IntBuffer indices=org.lwjgl.BufferUtils.createIntBuffer(mesh.indices.length);
        for(int i=0;i<mesh.indices.length;i+=3)if(body[root(parent,mesh.indices[i])])indices.put(mesh.indices,i,3);
        indices.flip();return indices;
    }
    private static int root(int[] parent,int i){while(parent[i]!=i){parent[i]=parent[parent[i]];i=parent[i];}return i;}
    CampWorker(MountainAssets assets)throws IOException{
        this(assets,TravellerRig.load(assets,"models/worker.fbx",false),"models/worker-work.fbx");
    }
    CampWorker(MountainAssets assets,TravellerRig rig,String clipPath)throws IOException{
        this.rig=rig;
        try(TravellerRig.Scene source=TravellerRig.open(assets,clipPath)){
            animationRig.readNodes(source.scene.mRootNode(),-1);
            if(source.scene.mNumAnimations()!=1)throw new IOException("Expected worker work clip");
            AIAnimation clip=AIAnimation.create(source.scene.mAnimations().get(0));
            duration=clip.mDuration();ticks=clip.mTicksPerSecond()>0?clip.mTicksPerSecond():30;
            if(duration<=0)throw new IOException("Invalid worker clip duration");
            for(int i=0;i<clip.mNumChannels();i++){
                AINodeAnim channel=AINodeAnim.create(clip.mChannels().get(i));
                Integer node=animationRig.nodeIds.get(channel.mNodeName().dataString());
                if(node==null)throw new IOException("Worker animation joint missing: "+channel.mNodeName().dataString());
                vector(node,0,channel.mPositionKeys());vector(node,7,channel.mScalingKeys());
                AIQuatKey.Buffer keys=channel.mRotationKeys();
                if(keys!=null){Track track=new Track(node,3,keys.remaining());
                    for(int k=0;k<track.times.length;k++){AIQuatKey key=keys.get(k);AIQuaternion q=key.mValue();track.times[k]=key.mTime();track.values[k]=new double[]{q.x(),q.y(),q.z(),q.w()};}tracks.add(track);}
            }
        }
    }
    private void vector(int node,int offset,AIVectorKey.Buffer keys){
        if(keys==null)return;Track track=new Track(node,offset,keys.remaining());
        for(int k=0;k<track.times.length;k++){AIVectorKey key=keys.get(k);AIVector3D v=key.mValue();track.times[k]=key.mTime();track.values[k]=new double[]{v.x(),v.y(),v.z()};}tracks.add(track);
    }
    double[][] pose(double seconds){
        double time=((seconds*ticks)%duration+duration)%duration;
        double[][] pose=animationRig.bindPose();for(Track track:tracks)track.sample(time,pose[track.node]);
        double[][] animated=animationRig.globals(pose),out=rig.globals(rig.bindPose());
        // Evaluate the clip's own FBX pivot/pre-rotation hierarchy before mapping bone globals.
        for(int i=0;i<rig.nodes.size();i++){
            Integer source=animationRig.nodeIds.get(rig.nodes.get(i).name);
            if(source!=null)System.arraycopy(animated[source],0,out[i],0,16);
        }
        return out;
    }
}
