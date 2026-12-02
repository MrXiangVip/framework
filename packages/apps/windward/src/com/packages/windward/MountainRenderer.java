package com.packages.windward;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL30.*;

/** Hidden GL context; only the framework creates a visible application window. */
final class MountainRenderer implements AutoCloseable {
    static final int WIDTH=900,HEIGHT=600;
    private long window;
    private GLFWErrorCallback errors;
    private int fbo,color,depth;
    private final java.util.List<StaticDraw> scene=new java.util.ArrayList<>();
    private final MountainFrustum frustum=new MountainFrustum();
    boolean culling=true;int sceneDraws;
    private static final class StaticDraw {
        final int id;final double x,y,z,radius;
        StaticDraw(int id,double x,double y,double z,double radius){this.id=id;this.x=x;this.y=y;this.z=z;this.radius=radius;}
    }
    private final java.util.Map<PlanetTerrain.Tile,StaticDraw> terrain=new java.util.LinkedHashMap<>();
    private PlanetTerrain.Tile terrainAnchor;
    private final java.util.Map<PlanetTerrain.Tile,int[]> waterLists=new java.util.LinkedHashMap<>();
    private final MountainWildlife wildlife=new MountainWildlife();
    private final MountainFireflies fireflies=new MountainFireflies();
    boolean firefliesEnabled=true;
    int terrainSize(){return terrain.size();}
    int sceneSize(){return scene.size()+terrain.size();}
    private static void surface(double x,double z){glMultMatrixd(MountainPlanet.frame(x,z).surface(x,z));}
    private void cache(double x,double y,double z,double radius,Runnable draw){
        int id=glGenLists(1);if(id==0)throw new IllegalStateException("Cannot cache static scene");
        MountainPlanet.Vec center=MountainPlanet.position(x,y,z);
        scene.add(new StaticDraw(id,center.x,center.y,center.z,radius+.1));
        glNewList(id,GL_COMPILE);glPushMatrix();surface(x,z);draw.run();glPopMatrix();glEndList();
    }
    private void cacheModel(String name,double x,double y,double z,double height,double angle,double radius){
        PlantedMesh plant=art.plant(name,x,y,z,height,angle,radius);
        cache(x,y+height/2,z,plant==null?art.radius(name,height,radius):plant.radius,
                ()->{if(plant==null)art.model(name,x,y,z,height,angle,radius);else art.planted(name,plant);});
    }
    private void drawScene(MountainWorld w,MountainCamera camera){
        streamTerrain(w);
        frustum.update(w,camera);sceneDraws=0;
        for(StaticDraw draw:terrain.values())if(!culling||frustum.visible(draw.x,draw.y,draw.z,draw.radius)){glCallList(draw.id);sceneDraws++;}
        for(StaticDraw draw:scene)if(!culling||frustum.visible(draw.x,draw.y,draw.z,draw.radius)){glCallList(draw.id);sceneDraws++;}
        glDisable(GL_TEXTURE_2D);glDisable(GL_ALPHA_TEST);glColor3f(1,1,1);
    }
    private ByteBuffer pixels;
    String device="";
    // Explicit profiling only: glFinish boundaries make GPU work attributable to stages.
    boolean profile;
    double sceneMs,characterMs,propsMs,readMs,copyMs,skinMs;
    private long stage(){if(profile)glFinish();return System.nanoTime();}
    private static double elapsed(long begin){return (System.nanoTime()-begin)/1e6;}
    private MountainArt art;
    void open(MountainWorld world)throws IOException{
        errors=GLFWErrorCallback.createPrint(System.err);errors.set();
        glfwInitHint(GLFW_PLATFORM,GLFW_PLATFORM_X11);
        if(!glfwInit())throw new IOException("OpenGL 初始化失败，请检查 DISPLAY");
        glfwDefaultWindowHints();glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,2);glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,1);
        window=glfwCreateWindow(64,64,"windward offscreen",0,0);
        if(window==0)throw new IOException("无法创建 OpenGL 上下文");
        glfwMakeContextCurrent(window);GL.createCapabilities();device=glGetString(GL_RENDERER);
        if(!GL.getCapabilities().OpenGL30&&!GL.getCapabilities().GL_ARB_framebuffer_object)throw new IOException("需要 framebuffer object 支持");
        fbo=glGenFramebuffers();glBindFramebuffer(GL_FRAMEBUFFER,fbo);
        color=glGenTextures();glBindTexture(GL_TEXTURE_2D,color);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGB,WIDTH,HEIGHT,0,GL_RGB,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color,0);
        depth=glGenRenderbuffers();glBindRenderbuffer(GL_RENDERBUFFER,depth);
        glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT24,WIDTH,HEIGHT);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth);
        if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new IOException("离屏缓冲创建失败");
        pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        glEnable(GL_DEPTH_TEST);glEnable(GL_NORMALIZE);glEnable(GL_COLOR_MATERIAL);
        glColorMaterial(GL_FRONT_AND_BACK,GL_AMBIENT_AND_DIFFUSE);glEnable(GL_LIGHTING);glEnable(GL_LIGHT0);
        glLightModelfv(GL_LIGHT_MODEL_AMBIENT,new float[]{.45f,.48f,.47f,1});
        glLightfv(GL_LIGHT0,GL_DIFFUSE,new float[]{.55f,.53f,.48f,1});
        glEnable(GL_FOG);glFogi(GL_FOG_MODE,GL_LINEAR);glFogfv(GL_FOG_COLOR,new float[]{.65f,.83f,.87f,1});
        glFogf(GL_FOG_START,65);glFogf(GL_FOG_END,180);
        art=new MountainArt();art.open();
        landscape(world);
    }
    void reload(MountainWorld world){
        for(StaticDraw draw:terrain.values())glDeleteLists(draw.id,1);terrain.clear();terrainAnchor=null;clearWater();
        for(StaticDraw draw:scene)glDeleteLists(draw.id,1);scene.clear();landscape(world);
    }
    BufferedImage render(MountainWorld w,MountainCamera camera){return render(w,camera,java.util.Collections.emptyList());}
    BufferedImage render(MountainWorld w,MountainCamera camera,java.util.List<MountainWorld> companions){
        camera.update(w);
        glBindFramebuffer(GL_FRAMEBUFFER,fbo);glViewport(0,0,WIDTH,HEIGHT);
        double elevation=DayNight.elevation(w.time,w.x,w.z);
        double daylight=DayNight.daylight(elevation);
        float[] sky=camera.globe?new float[]{.008f,.012f,.025f,1}:DayNight.sky(DayNight.elevation(w.time,w.x,w.z));
        glClearColor(sky[0],sky[1],sky[2],1);glFogfv(GL_FOG_COLOR,sky);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        float ambient=(float)(camera.globe?.16:.13+.32*daylight);
        glLightModelfv(GL_LIGHT_MODEL_AMBIENT,new float[]{ambient*.94f,ambient*.98f,ambient,1});
        float solar=camera.globe?1:(float)PolarBiome.smooth((elevation+.04)/.12);
        glLightfv(GL_LIGHT0,GL_DIFFUSE,new float[]{.62f*solar,.58f*solar,.51f*solar,1});
        glMatrixMode(GL_PROJECTION);glLoadIdentity();
        double top=.1*Math.tan(Math.toRadians(65)/2);glFrustum(-top*WIDTH/HEIGHT,top*WIDTH/HEIGHT,-top,top,.1,camera.farClip());
        glMatrixMode(GL_MODELVIEW);glLoadIdentity();
        // Camera-relative tangent frame keeps render coordinates small and local up radial.
        lookAt(camera.eyeX-w.x,camera.eyeY,camera.eyeZ-w.z,0,camera.targetAltitude(w),0);
        if(camera.globe)glDisable(GL_FOG);else glEnable(GL_FOG);
        glMultMatrixd(MountainPlanet.frame(w.x,w.z).inverse());
        MountainPlanet.Vec sun=DayNight.sun(w.time);
        glLightfv(GL_LIGHT0,GL_POSITION,new float[]{(float)sun.x,(float)sun.y,(float)sun.z,0});
        long begin=profile?stage():0;
        streamTerrain(w);
        java.util.List<MountainFireflies.Sample> glow=new java.util.ArrayList<>();
        if(firefliesEnabled&&!camera.globe)for(MountainFireflies.Spawn spawn:fireflies.active()){
            MountainFireflies.Sample sample=MountainFireflies.sample(spawn,w.time);
            if(sample.brightness>.001)glow.add(sample);
        }
        fireflyLights(w,glow);
        campLight(w);
        drawScene(w,camera);
        drawWater(w,camera);
        drawWildlife(w);
        if(profile){glFinish();sceneMs=elapsed(begin);begin=stage();}
        glPushMatrix();surface(w.x,w.z);contactShadow(w);
        if(w.boat.active)boat(w);
        art.profile=profile;art.character(w);glPopMatrix();
        if(profile){glFinish();characterMs=elapsed(begin);skinMs=art.skinMs;begin=stage();}
        if(MountainPlanet.distance(w.x,w.z,CampWorker.X,CampWorker.Z)<100){
            glPushMatrix();surface(CampWorker.X,CampWorker.Z);art.campWorker(w.time);glPopMatrix();
        }
        if(MountainPlanet.distance(w.x,w.z,MountainVillage.X,MountainVillage.Z)<140){
            glPushMatrix();surface(MountainVillage.MILL_X,MountainVillage.MILL_Z);art.windmill(w.time);glPopMatrix();
            MountainVillage.Carrier carrier=MountainVillage.carrier(w.time);
            glPushMatrix();surface(carrier.x,carrier.z);art.carrier(w.time);glPopMatrix();
        }
        traversalObjects(w);
        combatObjects(w,art);
        if(MountainPlanet.distance(w.x,w.z,22,-25)<250){glPushMatrix();surface(22,-25);puzzleObjects(w);glPopMatrix();}
        campFlames(w);
        waterRipples(w);
        if(profile){glFinish();propsMs=elapsed(begin);begin=stage();}
        double handX=art.handX,handY=art.handY,handZ=art.handZ;
        for(MountainWorld other:companions)if(MountainPlanet.distance(w.x,w.z,other.x,other.z)<140){
            glPushMatrix();surface(other.x,other.z);contactShadow(other);if(other.boat.active)boat(other);art.character(other);glPopMatrix();
        }
        art.handX=handX;art.handY=handY;art.handZ=handZ;
        drawFireflies(glow);
        glReadPixels(0,0,WIDTH,HEIGHT,GL_BGRA,GL_UNSIGNED_INT_8_8_8_8_REV,pixels);
        if(profile){readMs=elapsed(begin);begin=System.nanoTime();}
        BufferedImage image=new BufferedImage(WIDTH,HEIGHT,BufferedImage.TYPE_INT_RGB);
        int[] dest=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        java.nio.IntBuffer packed=pixels.asIntBuffer();
        for(int row=0;row<HEIGHT;row++){packed.position((HEIGHT-1-row)*WIDTH);packed.get(dest,row*WIDTH,WIDTH);}
        if(profile)copyMs=elapsed(begin);
        return image;
    }
    private static void boat(MountainWorld w){
        glPushMatrix();glTranslated(w.x,MountainBoat.DECK-.12,w.z);glRotated(Math.toDegrees(w.visualFacing),0,1,0);
        glDisable(GL_TEXTURE_2D);
        // A five-sided wooden hull, pointed bow, plank deck and low gunwales.
        double[][] rim={{-.72,-1.35},{.72,-1.35},{.85,.65},{0,1.75},{-.85,.65}};
        for(int i=0;i<rim.length;i++){
            double[] a=rim[i],b=rim[(i+1)%rim.length];
            tri(a[0],.2,a[1],b[0],.2,b[1],b[0]*.65,-.38,b[1]*.85,0x87512f);
            tri(a[0],.2,a[1],b[0]*.65,-.38,b[1]*.85,a[0]*.65,-.38,a[1]*.85,0x87512f);
            tri(0,.12,0,b[0],.12,b[1],a[0],.12,a[1],0xc79b60);
        }
        for(int side:new int[]{-1,1})box(side*.72,.22,-.35,.065,.10,.98,0x65402b);
        box(0,.22,-1.28,.72,.10,.065,0x65402b);
        // Rear tiller and a forward locker keep the traveller's standing area open.
        box(0,.38,-.85,.045,.22,.045,0x60412c);box(0,.58,-.65,.045,.045,.25,0x60412c);
        box(0,.23,.85,.35,.12,.32,0xa47443);
        glPopMatrix();
    }
    private static void puzzleObjects(MountainWorld w){
        MountainPuzzle p=w.puzzle;
        double py=MountainWorld.ground(MountainPuzzle.X,MountainPuzzle.PLATE_Z);
        cylinder(MountainPuzzle.X,py+.03,MountainPuzzle.PLATE_Z,1.25,.12,1.25,p.powered?0x75d9bb:0xc2b471,12);
        box(MountainPuzzle.X,p.stoneY()+.7,p.stoneZ,.7,.7,.7,p.powered?0x90c8b3:0x9eaa9c);
        box(MountainPuzzle.X,p.stoneY()+1.42,p.stoneZ,.3,.025,.3,0xe0d08b);
        double tx=MountainPuzzle.TERMINAL_X,tz=MountainPuzzle.TERMINAL_Z,ty=MountainWorld.ground(tx,tz);
        cylinder(tx,ty+.9,tz,.48,.12,.48,p.powered?0x75d9bb:0x847968,8);
        glDisable(GL_LIGHTING);glLineWidth(3);color(p.powered?0x75d9bb:0x8d886a);glBegin(GL_LINE_STRIP);
        for(int i=0;i<=24;i++){double u=i/24.,x=MountainPuzzle.X+(tx-MountainPuzzle.X)*u,z=MountainPuzzle.PLATE_Z+(tz-MountainPuzzle.PLATE_Z)*u;glVertex3d(x,MountainWorld.ground(x,z)+.18,z);}
        glEnd();glLineWidth(1);
        if(w.journey.complete){
            double towerY=MountainWorld.ground(15,-25);
            glPushMatrix();glTranslated(15,towerY+8.2,-25);glRotated(w.time*65,0,1,0);
            glColor3d(.65,.97,.86);glBegin(GL_LINES);
            for(int i=0;i<4;i++){double angle=i*Math.PI/2;glVertex3d(0,0,0);glVertex3d(Math.cos(angle)*3.1,.5,Math.sin(angle)*3.1);}
            glEnd();glPopMatrix();
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);glColor4d(.5,.95,.84,.2);
            glBegin(GL_QUADS);
            for(int i=0;i<12;i++){double a=i*Math.PI/6,b=(i+1)*Math.PI/6;glVertex3d(15+Math.cos(a)*.7,towerY+10.5,-25+Math.sin(a)*.7);glVertex3d(15+Math.cos(b)*.7,towerY+10.5,-25+Math.sin(b)*.7);glVertex3d(15+Math.cos(b)*.7,towerY+24,-25+Math.sin(b)*.7);glVertex3d(15+Math.cos(a)*.7,towerY+24,-25+Math.sin(a)*.7);}
            glEnd();glDepthMask(true);glDisable(GL_BLEND);
        }
        glEnable(GL_LIGHTING);
    }
    private static void puzzleRails(){
        // Narrow rails communicate the allowed push direction, with a bright receiver.
        for(double z=MountainPuzzle.MIN_Z;z<=MountainPuzzle.MAX_Z;z+=.5){
            for(int side:new int[]{-1,1})box(MountainPuzzle.X+side*.9,MountainWorld.ground(MountainPuzzle.X+side*.9,z)+.04,z,.05,.04,.25,0xb4ab8a);
        }
    }
    private static void combatObjects(MountainWorld w,MountainArt art){
        MountainCombat c=w.combat;double floor=MountainWorld.ground(c.x,c.z);
        if(MountainPlanet.distance(w.x,w.z,c.x,c.z)<250){
        glPushMatrix();surface(c.x,c.z);
        if(c.enemyHealth>0){
            glPushMatrix();glTranslated(c.x,floor,c.z);glRotated(Math.toDegrees(c.facing),0,1,0);
            int stone=c.enemyHurt>0?0xffe9b4:0x879d9b;
            double stride=c.state==MountainCombat.State.CHASE||c.state==MountainCombat.State.RETURN?Math.sin(w.time*9)*.13:0;
            box(-.28,.3+stride,0,.22,.3,.28,stone);box(.28,.3-stride,0,.22,.3,.28,stone);
            box(0,1.05,0,.55,.48,.35,stone);box(0,1.83,0,.37,.3,.32,stone);
            box(-.17,1.87,.33,.065,.065,.02,0xf3d16c);box(.17,1.87,.33,.065,.065,.02,0xf3d16c);
            double reach=c.state==MountainCombat.State.WINDUP?-.35:c.state==MountainCombat.State.RECOVERY&&c.timer<.25?.8:.15;
            box(-.73,1.0,reach,.23,.35,.24,stone);box(.73,1.0,reach,.23,.35,.24,stone);
            glPopMatrix();
            if(c.state==MountainCombat.State.WINDUP){
                glDisable(GL_LIGHTING);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
                glColor4d(1,.28,.12,.25+c.timer*.3);glBegin(GL_TRIANGLE_FAN);glVertex3d(c.x,floor+.04,c.z);
                for(int i=0;i<=24;i++){double angle=c.facing-1.26+i*2.52/24,px=c.x+Math.sin(angle)*2.35,pz=c.z+Math.cos(angle)*2.35;glVertex3d(px,MountainTraversal.floor(px,pz)+.045,pz);}
                glEnd();glDepthMask(true);glDisable(GL_BLEND);glEnable(GL_LIGHTING);
            }
        }else{cylinder(c.x,floor,c.z,.65,.25,.45,0x879d9b,6);box(c.x+.5,floor+.23,c.z+.3,.25,.2,.25,0x879d9b);}
        glPopMatrix();}
        if(!w.boat.active&&w.grounded&&!w.swimming()&&w.swimBlend<.1&&!w.climbing&&!w.gliding&&!w.puzzle.pushing&&c.health>0){
            glPushMatrix();surface(w.x,w.z);glTranslated(w.x,w.y,w.z);glRotated(Math.toDegrees(w.visualFacing),0,1,0);
            double slash=c.attackTime<0?0:Math.sin(Math.min(1,c.attackTime/.5)*Math.PI);
            glTranslated(art.handX,art.handY,art.handZ);glRotated(-35+slash*140,0,1,0);glRotated(65-slash*55,1,0,0);
            box(0,-.12,0,.055,.16,.055,0x66513a);box(0,.04,0,.19,.04,.06,0xc7ab63);box(0,.6,0,.07,.52,.035,0xd6eff0);
            glPopMatrix();
        }
    }
    private void traversalObjects(MountainWorld w){
        double y=MountainWorld.ground(MountainJourney.CACHE_X,MountainJourney.CACHE_Z);
        glPushMatrix();surface(MountainJourney.CACHE_X,MountainJourney.CACHE_Z);
        art.chest(MountainJourney.CACHE_X,y,MountainJourney.CACHE_Z,w.journey.treasure);
        glPopMatrix();
        if(w.gliding){
            glPushMatrix();surface(w.x,w.z);glTranslated(w.x,w.y,w.z);glRotated(Math.toDegrees(w.visualFacing),0,1,0);
            glDisable(GL_CULL_FACE);
            tri(-2,2.8,.5,0,3.25,-.65,2,2.8,.5,0x58b6b4);
            tri(-2,2.8,.5,2,2.8,.5,0,2.9,1.1,0xe5d6a1);
            glDisable(GL_LIGHTING);glColor3f(.35f,.3f,.22f);glBegin(GL_LINES);
            for(int side:new int[]{-1,1}){glVertex3d(side*1.8,2.8,.5);glVertex3d(side*.45,2.15,0);}
            glEnd();glEnable(GL_LIGHTING);glPopMatrix();
        }
    }
    private static void contactShadow(MountainWorld w){
        double floor=w.floor(),air=Math.max(0,w.y-floor),radius=.42+air*.08;
        glDisable(GL_LIGHTING);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        glColor4d(.08,.14,.12,.24/(1+air));glBegin(GL_TRIANGLE_FAN);glVertex3d(w.x,floor+.025,w.z);
        for(int i=0;i<=24;i++){double a=i*Math.PI/12,dx=Math.cos(a)*radius,dz=Math.sin(a)*radius;
            MountainPlanet.Move p=MountainPlanet.advance(w.x,w.z,dx,dz);
            glColor4d(.08,.14,.12,0);glVertex3d(w.x+dx,w.floorAt(p.x,p.z)+.025,w.z+dz);}
        glEnd();glDepthMask(true);glDisable(GL_BLEND);glEnable(GL_LIGHTING);
    }
    private static void lookAt(double ex,double ey,double ez,double tx,double ty,double tz){
        double fx=tx-ex,fy=ty-ey,fz=tz-ez,n=Math.sqrt(fx*fx+fy*fy+fz*fz);fx/=n;fy/=n;fz/=n;
        double sx=-fz,sz=fx,sn=Math.hypot(sx,sz);sx/=sn;sz/=sn;
        double ux=-sz*fy,uy=sz*fx-sx*fz,uz=sx*fy;
        glMultMatrixd(new double[]{sx,ux,-fx,0,0,uy,-fy,0,sz,uz,-fz,0,0,0,0,1});glTranslated(-ex,-ey,-ez);
    }
    private void streamTerrain(MountainWorld w){
        PlanetTerrain.Tile anchor=PlanetTerrain.leaf(w.x,w.z);
        if(anchor.equals(terrainAnchor))return;
        MountainPlanet.Vec n=PlanetTerrain.direction(anchor.face,anchor.u()+anchor.size()/2,anchor.v()+anchor.size()/2);
        java.util.Set<PlanetTerrain.Tile> wanted=PlanetTerrain.select(MountainPlanet.longitude(n),MountainPlanet.latitude(n));
        java.util.Iterator<java.util.Map.Entry<PlanetTerrain.Tile,StaticDraw>> it=terrain.entrySet().iterator();
        while(it.hasNext()){java.util.Map.Entry<PlanetTerrain.Tile,StaticDraw> e=it.next();if(!wanted.contains(e.getKey())){glDeleteLists(e.getValue().id,1);int[] water=waterLists.remove(e.getKey());if(water!=null)for(int id:water)glDeleteLists(id,1);it.remove();}}
        for(PlanetTerrain.Tile tile:wanted)if(!terrain.containsKey(tile)){
            int id=glGenLists(1);if(id==0)throw new IllegalStateException("Cannot allocate planet patch");
            MountainPlanet.Vec center=tile.center();
            glNewList(id,GL_COMPILE);double radius=planetPatch(tile,center);
            if(tile.level==PlanetTerrain.DEPTH)for(PlanetTerrain.Prop prop:w.terrain.props(tile)){
                glPushMatrix();surface(prop.x,prop.z);
                boolean stone=prop.model.equals("rock")||prop.model.equals("roundrock")||prop.model.equals("coast-rock");
                double base=ExpeditionBiome.propBase(prop.model,prop.x,prop.z,prop.height);
                PlantedMesh plant=art.plant(prop.model,prop.x,base,prop.z,prop.height,prop.angle,stone?prop.r:0);
                if(plant==null)art.model(prop.model,prop.x,base,prop.z,prop.height,prop.angle,stone?prop.r:0);else art.planted(prop.model,plant);
                radius=Math.max(radius,MountainPlanet.position(prop.x,base+prop.height/2,prop.z).sub(center).length()+(plant==null?art.radius(prop.model,prop.height,stone?prop.r:0):plant.radius));
                glPopMatrix();
            }
            glEndList();terrain.put(tile,new StaticDraw(id,center.x,center.y,center.z,radius+.1));
            if(tile.level==PlanetTerrain.DEPTH)cacheWater(tile);
        }
        wildlife.update(wanted,anchor);
        fireflies.update(wanted,MountainPlanet.longitude(n),MountainPlanet.latitude(n));
        terrainAnchor=anchor;
    }
    private void clearWater(){for(int[] ids:waterLists.values())for(int id:ids)glDeleteLists(id,1);waterLists.clear();}
    private void cacheWater(PlanetTerrain.Tile tile){
        int count=PlanetTerrain.SEGMENTS;double step=tile.size()/count;boolean wet=false;
        MountainPlanet.Vec[][] points=new MountainPlanet.Vec[count+1][count+1];
        for(int z=0;z<=count;z++)for(int x=0;x<=count;x++){
            points[z][x]=PlanetTerrain.vertex(tile.face,tile.u()+x*step,tile.v()+z*step);
            wet|=points[z][x].length()<MountainPlanet.RADIUS+MountainPlanet.WATER;
        }
        if(!wet)return;
        int[] ids={glGenLists(1),glGenLists(1)};waterLists.put(tile,ids);
        for(int layer=0;layer<2;layer++){
            if(ids[layer]==0)throw new IllegalStateException("Cannot cache water detail");
            glNewList(ids[layer],GL_COMPILE);glBegin(GL_TRIANGLES);
            for(int z=0;z<count;z++)for(int x=0;x<count;x++){
                waterTriangle(points[z][x],points[z][x+1],points[z+1][x],layer+1);
                waterTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1],layer+1);
            }
            glEnd();glEndList();
        }
    }
    private void drawWater(MountainWorld w,MountainCamera camera){
        if(!camera.globe){
            glEnable(GL_LIGHTING);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            for(int layer=0;layer<2;layer++){
                art.bindTexture(layer==0?"water-normal":"water-foam");
                glMatrixMode(GL_TEXTURE);glPushMatrix();glTranslated(w.time*(layer==0?.035:.012),w.time*(layer==0?.018:-.008),0);glMatrixMode(GL_MODELVIEW);
                for(java.util.Map.Entry<PlanetTerrain.Tile,int[]> entry:waterLists.entrySet()){
                    StaticDraw bounds=terrain.get(entry.getKey());
                    if(bounds!=null&&(!culling||frustum.visible(bounds.x,bounds.y,bounds.z,bounds.radius)))glCallList(entry.getValue()[layer]);
                }
                glMatrixMode(GL_TEXTURE);glPopMatrix();glMatrixMode(GL_MODELVIEW);
            }
            glDepthMask(true);glDisable(GL_BLEND);glDisable(GL_TEXTURE_2D);glEnable(GL_LIGHTING);
        }
        if(MountainPlanet.distance(w.x,w.z,ExpeditionBiome.FALL_X,ExpeditionBiome.FALL_Z)<130){
            glPushMatrix();surface(ExpeditionBiome.FALL_X,ExpeditionBiome.FALL_Z);glEnable(GL_LIGHTING);
            glMatrixMode(GL_TEXTURE);glPushMatrix();glTranslated(0,w.time*.35,0);glMatrixMode(GL_MODELVIEW);
            art.model("waterfall",ExpeditionBiome.FALL_X,MountainPlanet.WATER+.02,ExpeditionBiome.FALL_Z,ExpeditionBiome.FALL_HEIGHT,0,0);
            glMatrixMode(GL_TEXTURE);glPopMatrix();glMatrixMode(GL_MODELVIEW);glEnable(GL_LIGHTING);glPopMatrix();
        }
        glColor3f(1,1,1);
    }
    private void drawWildlife(MountainWorld w){
        for(MountainWildlife.Spawn spawn:wildlife.active()){
            MountainWildlife.Sample s=MountainWildlife.sample(spawn,w.time,w.x,w.z);
            MountainPlanet.Vec p=MountainPlanet.position(s.x,s.y,s.z);
            if(culling&&!frustum.visible(p.x,p.y,p.z,2))continue;
            glPushMatrix();surface(s.x,s.z);glTranslated(s.x,s.y,s.z);glRotated(Math.toDegrees(s.heading),0,1,0);
            if(spawn.bird&&ExpeditionBiome.tropical(s.x,s.z)&&MountainWorld.ground(s.x,s.z)<MountainPlanet.WATER+4)art.coastBird(s.flap);else art.flying(spawn.bird,s.flap);glPopMatrix();
        }
    }
    private double planetPatch(PlanetTerrain.Tile tile,MountainPlanet.Vec center){
        int count=PlanetTerrain.SEGMENTS;double step=tile.size()/count;
        MountainPlanet.Vec[][] points=new MountainPlanet.Vec[count+1][count+1];
        double radius=0;
        for(int z=0;z<=count;z++)for(int x=0;x<=count;x++){
            MountainPlanet.Vec p=PlanetTerrain.vertex(tile.face,tile.u()+x*step,tile.v()+z*step);points[z][x]=p;
            radius=Math.max(radius,p.sub(center).length()+tile.skirt());
            radius=Math.max(radius,p.unit().mul(MountainPlanet.RADIUS+MountainPlanet.WATER).sub(center).length()+.1);
        }
        // The same finest-grid vertices feed collision. Coarser patches use subsets; skirts hide LOD edge cracks.
        int[][] materials=new int[count][count];
        for(int z=0;z<count;z++)for(int x=0;x<count;x++){
            MountainPlanet.Vec n=PlanetTerrain.direction(tile.face,tile.u()+(x+.5)*step,tile.v()+(z+.5)*step);
            int material=ExpeditionBiome.material(MountainPlanet.longitude(n),MountainPlanet.latitude(n));
            materials[z][x]=material>2?2:material;
        }
        for(int material=0;material<3;material++){
            art.groundTexture(material);glColor3f(1,1,1);glBegin(GL_TRIANGLES);
            for(int z=0;z<count;z++)for(int x=0;x<count;x++){
                MountainPlanet.Vec n=PlanetTerrain.direction(tile.face,tile.u()+(x+.5)*step,tile.v()+(z+.5)*step);
                double px=MountainPlanet.longitude(n),pz=MountainPlanet.latitude(n);
                boolean path=material==1;
                if(materials[z][x]!=material)continue;
                planetTriangle(points[z][x],points[z][x+1],points[z+1][x],path);
                planetTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1],path);
            }
            glEnd();
        }
        // Shore materials feather per vertex instead of switching on whole grid triangles.
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        glEnable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(-1,-1);
        for(int material=3;material<6;material++){
            art.groundTexture(material);glBegin(GL_TRIANGLES);
            for(int z=0;z<count;z++)for(int x=0;x<count;x++){
                shoreTriangle(points[z][x],points[z][x+1],points[z+1][x],material);
                shoreTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1],material);
            }
            glEnd();
        }
        glDisable(GL_POLYGON_OFFSET_FILL);glDepthMask(true);glDisable(GL_BLEND);
        // Blend soil/snow per vertex over the grass, rather than producing square habitat edges.
        art.groundTexture(true);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);glEnable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(-1,-1);glBegin(GL_TRIANGLES);
        for(int z=0;z<count;z++)for(int x=0;x<count;x++){
            planetTriangle(points[z][x],points[z][x+1],points[z+1][x],false,true);
            planetTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1],false,true);
        }
        glEnd();
        // Snow needs its own neutral surface: tinting the dirt texture leaves brown ice.
        glDisable(GL_TEXTURE_2D);glEnable(GL_LIGHTING);glPolygonOffset(-2,-2);glBegin(GL_TRIANGLES);
        for(int z=0;z<count;z++)for(int x=0;x<count;x++){
            polarTriangle(points[z][x],points[z][x+1],points[z+1][x]);
            polarTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1]);
        }
        glEnd();glEnable(GL_LIGHTING);glDisable(GL_POLYGON_OFFSET_FILL);glDepthMask(true);glDisable(GL_BLEND);
        art.groundTexture(false);glBegin(GL_TRIANGLES);
        for(int side=0;side<4;side++)for(int i=0;i<count;i++){
            MountainPlanet.Vec a=side==0?points[0][i]:side==1?points[count][i]:side==2?points[i][0]:points[i][count];
            MountainPlanet.Vec b=side==0?points[0][i+1]:side==1?points[count][i+1]:side==2?points[i+1][0]:points[i+1][count];
            MountainPlanet.Vec c=a.mul(1-tile.skirt()/a.length()),d=b.mul(1-tile.skirt()/b.length());
            planetTriangle(a,b,c,false);planetTriangle(b,d,c,false);
        }
        glEnd();glDisable(GL_TEXTURE_2D);
        // Opaque lit water writes depth and follows solar illumination, including at night.
        // Clip every surface triangle to its shoreline rather than covering dry land with a sphere.
        glEnable(GL_LIGHTING);glBegin(GL_TRIANGLES);
        for(int z=0;z<count;z++)for(int x=0;x<count;x++){
            waterTriangle(points[z][x],points[z][x+1],points[z+1][x]);
            waterTriangle(points[z+1][x+1],points[z+1][x],points[z][x+1]);
        }
        glEnd();glEnable(GL_LIGHTING);glColor3f(1,1,1);
        return radius;
    }
    /** Small static batches keep thousands of grounded tufts cheap to draw and cull. */
    private void meadowGrass(MountainWorld w){
        java.util.Random random=new java.util.Random(0x4d4541444f57L);
        for(int gz=0;gz<12;gz++)for(int gx=0;gx<12;gx++){
            double cx=-44+gx*8,cz=-42+gz*8;
            java.util.List<double[]> spots=new java.util.ArrayList<>();
            for(int i=0;i<40;i++){
                double x=cx-4+random.nextDouble()*8,z=cz-4+random.nextDouble()*8;
                if(random.nextDouble()>.35+.6*GrassGround.variation(MountainPlanet.normal(x,z))||!GrassGround.accepts(w,x,z))continue;
                spots.add(new double[]{x,z,.13+random.nextDouble()*.23,random.nextDouble()*360});
            }
            if(spots.isEmpty())continue;
            int id=glGenLists(1);if(id==0)throw new IllegalStateException("Cannot cache meadow grass");
            MountainPlanet.Vec center=MountainPlanet.position(cx,MountainWorld.ground(cx,cz),cz);
            double radius=0;
            java.util.List<PlantedMesh> plants=new java.util.ArrayList<>();
            java.util.List<String> species=new java.util.ArrayList<>();
            for(double[] s:spots){
                double ground=MountainWorld.ground(s[0],s[1]);
                String name=random.nextDouble()<.55?"meadow-tuft":random.nextDouble()<.3?"meadow-tall":"grass";species.add(name);
                PlantedMesh plant=art.plant(name,s[0],ground,s[1],s[2],s[3],0);plants.add(plant);
                radius=Math.max(radius,MountainPlanet.position(s[0],ground+s[2]/2,s[1]).sub(center).length()+plant.radius);
            }
            scene.add(new StaticDraw(id,center.x,center.y,center.z,radius+.1));
            glNewList(id,GL_COMPILE);
            for(int i=0;i<spots.size();i++){
                double[] s=spots.get(i);glPushMatrix();surface(s[0],s[1]);art.planted(species.get(i),plants.get(i));glPopMatrix();
            }
            glEndList();
        }
    }
    private static void shoreTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c,int material){
        double aa=shoreAlpha(a,material),ab=shoreAlpha(b,material),ac=shoreAlpha(c,material);
        if(Math.max(aa,Math.max(ab,ac))<=0)return;
        MountainPlanet.Vec normal=b.sub(a).cross(c.sub(a));if(normal.dot(a)<0)normal=normal.mul(-1);
        glNormal3d(normal.x,normal.y,normal.z);shoreVertex(a,aa);shoreVertex(b,ab);shoreVertex(c,ac);
    }
    private static double shoreAlpha(MountainPlanet.Vec p,int material){
        MountainPlanet.Vec n=p.unit();double x=MountainPlanet.longitude(n),z=MountainPlanet.latitude(n),h=p.length()-MountainPlanet.RADIUS;
        double exterior=smooth((Math.hypot(x,z)-65)/35);
        exterior=Math.max(exterior,smooth((34-Math.hypot(x-ExpeditionBiome.BRIDGE_X,z-ExpeditionBiome.BRIDGE_Z))/10));
        double alpha=material==3?smooth((MountainPlanet.WATER+4.5-h)/2.5):material==4?smooth((MountainPlanet.WATER+.9-h)/1.0)
                :.55*smooth((MountainPlanet.WATER+5-h)/2)*smooth((h-MountainPlanet.WATER-1.7)/1.2)*smooth((MountainPlanet.moisture(n)-.45)/.25);
        if(GrassGround.path(x,z))alpha=0;
        return alpha*exterior*(1-PolarBiome.coverage(n));
    }
    private static void shoreVertex(MountainPlanet.Vec p,double alpha){
        glColor4d(1,1,1,alpha);
        glTexCoord2d((p.x+p.y*.37)/5,(p.z+p.y*.23)/5);glVertex3d(p.x,p.y,p.z);
    }
    private static void planetTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c,boolean path){
        planetTriangle(a,b,c,path,false);
    }
    private static void planetTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c,boolean path,boolean overlay){
        MountainPlanet.Vec normal=b.sub(a).cross(c.sub(a));
        if(normal.dot(a)<0)normal=normal.mul(-1);
        glNormal3d(normal.x,normal.y,normal.z);
        planetVertex(a,path,overlay);planetVertex(b,path,overlay);planetVertex(c,path,overlay);
    }
    private static void planetVertex(MountainPlanet.Vec p,boolean path,boolean overlay){
        MountainPlanet.Vec n=p.unit();double h=p.length()-MountainPlanet.RADIUS;
        double wet=MountainPlanet.moisture(n);
        int tint=wet>.55?0xa8c788:0xd5d896;
        tint=mix(tint,0xd4bd8e,smooth((h-20)/16));
        tint=mix(tint,0xf0eee1,smooth((Math.abs(n.z)-.76)/.13));
        tint=mix(0xe7d5ad,tint,smooth((h-MountainPlanet.WATER)/3));
        // Retain the authored valley's existing materials, including its path.
        double start=MountainPlanet.distance(0,0,MountainPlanet.longitude(n),MountainPlanet.latitude(n));
        double exterior=smooth((start-60)/50);
        if(overlay){
            double rock=smooth((h-24)/12),snow=smooth((Math.abs(n.z)-.76)/.13);
            int soil=mix(mix(0xe7d5ad,0xbcb8ab,rock),0xf0eee1,snow);
            soil=mix(soil,n.z>0?0xd9edf3:0xf3f7fc,PolarBiome.coverage(n));
            glColor4d((soil>>16&255)/255.,(soil>>8&255)/255.,(soil&255)/255.,exterior*Math.max(rock,snow));
        }else{
            int grass=mix(0xb4c3a0,0xf2edc7,GrassGround.variation(n));
            color(path?0xffffff:mix(grass,tint,exterior));
        }
        // Continuous world-direction texturing; no resource allocation per rendered frame.
        glTexCoord2d((p.x+p.y*.37)/5,(p.z+p.y*.23)/5);glVertex3d(p.x,p.y,p.z);
    }
    private static void polarTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c){
        if(PolarBiome.coverage(a.unit())+PolarBiome.coverage(b.unit())+PolarBiome.coverage(c.unit())==0)return;
        MountainPlanet.Vec normal=b.sub(a).cross(c.sub(a));if(normal.dot(a)<0)normal=normal.mul(-1);
        glNormal3d(normal.x,normal.y,normal.z);polarVertex(a);polarVertex(b);polarVertex(c);
    }
    private static void polarVertex(MountainPlanet.Vec p){
        MountainPlanet.Vec n=p.unit();
        double grain=.91+.025*Math.sin(p.x*2.7)*Math.cos(p.z*3.1+p.y)
                +.05*Math.sin(n.x*19+n.y*13);
        int tint=n.z>0?0xd9edf3:0xf3f7fc;
        glColor4d((tint>>16&255)/255.*grain,(tint>>8&255)/255.*grain,(tint&255)/255.*grain,PolarBiome.coverage(n));
        glVertex3d(p.x,p.y,p.z);
    }
    private static double smooth(double t){t=MountainCamera.clamp(t,0,1);return t*t*(3-2*t);}
    private static int mix(int a,int b,double t){
        int r=(int)((a>>16&255)*(1-t)+(b>>16&255)*t),g=(int)((a>>8&255)*(1-t)+(b>>8&255)*t),bl=(int)((a&255)*(1-t)+(b&255)*t);
        return r<<16|g<<8|bl;
    }
    private static final class WaterPoint {
        final MountainPlanet.Vec point;final double depth;
        WaterPoint(MountainPlanet.Vec p,double d){point=p.unit().mul(MountainPlanet.RADIUS+MountainPlanet.WATER);depth=d;}
    }
    private static void waterTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c){waterTriangle(a,b,c,0);}
    private static void waterTriangle(MountainPlanet.Vec a,MountainPlanet.Vec b,MountainPlanet.Vec c,int detail){
        double level=MountainPlanet.RADIUS+MountainPlanet.WATER;
        double ah=a.length(),bh=b.length(),ch=c.length();
        if(ah>=level&&bh>=level&&ch>=level)return;
        MountainPlanet.Vec[] triangle={a,b,c};WaterPoint[] polygon=new WaterPoint[4];int count=0;
        MountainPlanet.Vec previous=c;double ph=ch;
        for(MountainPlanet.Vec next:triangle){
            double nh=next.length();
            if((ph<level)!=(nh<level)){
                double t=(level-ph)/(nh-ph);polygon[count++]=new WaterPoint(previous.mul(1-t).add(next.mul(t)),0);
            }
            if(nh<level)polygon[count++]=new WaterPoint(next,level-nh);
            previous=next;ph=nh;
        }
        for(int i=1;i<count-1;i++){waterVertex(polygon[0],detail);waterVertex(polygon[i],detail);waterVertex(polygon[i+1],detail);}
    }
    private static void waterVertex(WaterPoint v,int detail){
        MountainPlanet.Vec normal=v.point.unit();glNormal3d(normal.x,normal.y,normal.z);
        double depth=smooth(v.depth/12),deep=smooth((v.depth-12)/35),variation=.025*Math.sin(v.point.x*.16+v.point.z*.11);
        color(mix(mix(0x8ddbc9,0x247fba,MountainCamera.clamp(depth+variation,0,1)),0x123d75,deep));
        if(detail>0){
            double alpha=detail==1?.12:.45*(1-smooth(v.depth/1.2));
            glColor4d(detail==1?.63:1,detail==1?.88:1,1,alpha);
            glTexCoord2d((v.point.x+v.point.y*.37)/5,(v.point.z+v.point.y*.23)/5);
        }
        MountainPlanet.Vec p=detail==0?v.point:v.point.unit().mul(v.point.length()+.035);
        glVertex3d(p.x,p.y,p.z);
    }
    private static void fireflyLights(MountainWorld w,java.util.List<MountainFireflies.Sample> samples){
        MountainPlanet.Vec player=MountainPlanet.position(w.x,w.y,w.z);
        java.util.List<MountainFireflies.Sample> nearest=new java.util.ArrayList<>(samples);
        nearest.sort(java.util.Comparator.comparingDouble(s->s.position.sub(player).length()));
        for(int i=0;i<4;i++){
            int light=GL_LIGHT2+i;
            if(i>=nearest.size()){glDisable(light);continue;}
            MountainFireflies.Sample s=nearest.get(i);
            double distance=s.position.sub(player).length();
            if(distance>=22){glDisable(light);continue;}
            float power=(float)(s.brightness*(1-PolarBiome.smooth((distance-16)/6))*.85);
            glEnable(light);
            glLightfv(light,GL_POSITION,new float[]{(float)s.position.x,(float)s.position.y,(float)s.position.z,1});
            glLightfv(light,GL_DIFFUSE,new float[]{.62f*power,power,.16f*power,1});
            glLightf(light,GL_CONSTANT_ATTENUATION,1);
            glLightf(light,GL_LINEAR_ATTENUATION,.35f);
            glLightf(light,GL_QUADRATIC_ATTENUATION,.22f);
        }
    }
    private static void drawFireflies(java.util.List<MountainFireflies.Sample> samples){
        if(samples.isEmpty())return;
        double[] matrix=new double[16];glGetDoublev(GL_MODELVIEW_MATRIX,matrix);
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|GL_CURRENT_BIT);
        glDisable(GL_LIGHTING);glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE);glDepthMask(false);
        // World-space camera-facing fans, depth-tested against all opaque scenery.
        for(MountainFireflies.Sample s:samples)for(int layer=0;layer<2;layer++){
            double radius=layer==0?.34:.065;
            glBegin(GL_TRIANGLE_FAN);
            glColor4d(.78,1,.28,s.brightness*(layer==0?.28:.95));
            glVertex3d(s.position.x,s.position.y,s.position.z);
            glColor4d(.5,.9,.12,0);
            for(int i=0;i<=16;i++){
                double a=i*Math.PI/8,dx=Math.cos(a)*radius,dy=Math.sin(a)*radius;
                glVertex3d(s.position.x+matrix[0]*dx+matrix[1]*dy,
                        s.position.y+matrix[4]*dx+matrix[5]*dy,
                        s.position.z+matrix[8]*dx+matrix[9]*dy);
            }
            glEnd();
        }
        glPopAttrib();
    }
    private static void campLight(MountainWorld w){
        if(MountainPlanet.distance(w.x,w.z,MountainCamp.FIRE_X,MountainCamp.FIRE_Z)>30){glDisable(GL_LIGHT1);return;}
        MountainPlanet.Vec p=MountainPlanet.position(MountainCamp.FIRE_X,MountainWorld.ground(MountainCamp.FIRE_X,MountainCamp.FIRE_Z)+.7,MountainCamp.FIRE_Z);
        glEnable(GL_LIGHT1);glLightfv(GL_LIGHT1,GL_POSITION,new float[]{(float)p.x,(float)p.y,(float)p.z,1});
        float flicker=(float)(.8+.1*Math.sin(w.time*13)+.1*Math.sin(w.time*19));
        glLightfv(GL_LIGHT1,GL_DIFFUSE,new float[]{flicker,.38f*flicker,.08f*flicker,1});
        glLightf(GL_LIGHT1,GL_CONSTANT_ATTENUATION,1);glLightf(GL_LIGHT1,GL_LINEAR_ATTENUATION,.8f);glLightf(GL_LIGHT1,GL_QUADRATIC_ATTENUATION,.25f);
    }
    private static void campFlames(MountainWorld w){
        double x=MountainCamp.FIRE_X,z=MountainCamp.FIRE_Z;
        if(MountainPlanet.distance(w.x,w.z,x,z)>100)return;
        glPushMatrix();surface(x,z);glTranslated(x,MountainWorld.ground(x,z)+.25,z);
        glDisable(GL_LIGHTING);glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);glDepthMask(false);
        for(int layer=0;layer<3;layer++)for(int plane=0;plane<3;plane++){
            double angle=plane*Math.PI/3,wide=.30-layer*.075;
            double height=(.85+.12*Math.sin(w.time*11+layer*2)+.08*Math.sin(w.time*17))*(1-layer*.23);
            double sway=.08*Math.sin(w.time*7+layer);
            glBegin(GL_TRIANGLES);glColor4d(1,.25+layer*.24,.025+layer*.13,.65);
            glVertex3d(-Math.cos(angle)*wide,0,-Math.sin(angle)*wide);glVertex3d(Math.cos(angle)*wide,0,Math.sin(angle)*wide);
            glColor4d(1,.65,.1,0);glVertex3d(sway,height,0);glEnd();
        }
        glDepthMask(true);glDisable(GL_BLEND);glEnable(GL_LIGHTING);glColor3f(1,1,1);glPopMatrix();
    }
    private static void waterRipples(MountainWorld w){
        if(!w.swimming())return;
        glDisable(GL_LIGHTING);glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        for(int ring=0;ring<3;ring++){
            double phase=(w.time*.5+ring/3.)%1,radius=.6+phase*2;
            glColor4d(.8,.96,.96,(1-phase)*.45);glBegin(GL_LINE_LOOP);
            for(int i=0;i<40;i++){
                double angle=i*Math.PI/20;MountainPlanet.Move p=MountainPlanet.advance(w.x,w.z,Math.cos(angle)*radius,Math.sin(angle)*radius);
                MountainPlanet.Vec v=MountainPlanet.position(p.x,MountainPlanet.WATER+.025,p.z);glVertex3d(v.x,v.y,v.z);
            }
            glEnd();
        }
        glDepthMask(true);glDisable(GL_BLEND);glEnable(GL_LIGHTING);glColor3f(1,1,1);
    }
    private void landscape(MountainWorld w){
        // The authored valley remains attached to its original small spherical region.
        // The rails and terminal pedestal never change during a journey.
        double railZ=(MountainPuzzle.MIN_Z+MountainPuzzle.MAX_Z)/2;
        double railY=MountainWorld.ground(MountainPuzzle.X,railZ),railRadius=0;
        for(double z=MountainPuzzle.MIN_Z;z<=MountainPuzzle.MAX_Z;z+=.5)
            for(int side:new int[]{-1,1}){
                double x=MountainPuzzle.X+side*.9,y=MountainWorld.ground(x,z)+.04;
                railRadius=Math.max(railRadius,Math.sqrt(.9*.9+(y-railY)*(y-railY)+(z-railZ)*(z-railZ))+.3);
            }
        cache(MountainPuzzle.X,railY,railZ,railRadius,MountainRenderer::puzzleRails);
        double terminalY=MountainWorld.ground(MountainPuzzle.TERMINAL_X,MountainPuzzle.TERMINAL_Z);
        cache(MountainPuzzle.TERMINAL_X,terminalY+.45,MountainPuzzle.TERMINAL_Z,.8,
            ()->cylinder(MountainPuzzle.TERMINAL_X,terminalY,MountainPuzzle.TERMINAL_Z,.55,.9,.4,0xb4b49b,8));
        for(MountainVillage.Prop prop:MountainVillage.PROPS)
            cacheModel(prop.model,prop.x,MountainWorld.ground(prop.x,prop.z)+prop.lift,prop.z,prop.height,prop.angle,prop.radius);
        for(MountainCamp.Prop prop:MountainCamp.PROPS)
            cacheModel(prop.model,prop.x,MountainWorld.ground(prop.x,prop.z)+prop.lift,prop.z,prop.height,prop.angle,prop.radius);
        double stumpY=MountainWorld.ground(CampWorker.STUMP_X,CampWorker.STUMP_Z);
        cache(CampWorker.STUMP_X,stumpY+.33,CampWorker.STUMP_Z,.55,()->{
            cylinder(CampWorker.STUMP_X,stumpY,CampWorker.STUMP_Z,.32,.62,.32,0x795437,10);
            cylinder(CampWorker.STUMP_X,stumpY+.62,CampWorker.STUMP_Z,.30,.03,.30,0xc49a64,10);
        });
        int treeIndex=0;
        for(MountainWorld.Obstacle t:w.trees){
            String name=treeIndex++%3==0?"birch":"tree";
            cacheModel(name,t.x,MountainWorld.ground(t.x,t.z),t.z,t.height+2,treeIndex*43,0);
        }
        int rockIndex=0;
        for(MountainWorld.Obstacle r:w.rocks)cacheModel(rockIndex++%2==0?"rock":"roundrock",r.x,MountainWorld.ground(r.x,r.z),r.z,r.height,rockIndex*29,r.r);
        cacheModel("tent",w.tent.x,MountainWorld.ground(w.tent.x,w.tent.z),w.tent.z,w.tent.height,25,w.tent.r);
        cacheModel("runestone",w.rune.x,MountainWorld.ground(w.rune.x,w.rune.z),w.rune.z,w.rune.height,15,w.rune.r);
        double base=MountainWorld.ground(-7,-14)-2,top=MountainTraversal.TOP;
        cache(-7,(base+top)/2,-14,8,()->{
            box(-7,(base+top)/2,-14,3,(top-base)/2,3,0x969888);
            box(-7,top-.12,-14,3,.12,3,0x99ab78);
            for(int row=0;row<6;row++)for(int side:new int[]{-1,1})box(-7+side*(.45+row%2*.2),top-4.7+row*.72,MountainTraversal.FRONT+.04,.24,.08,.09,0xe7d4a1);
        });
        for(int i=1;i<MountainJourney.ROUTE.length;i++){
            double px=MountainJourney.ROUTE[i][0]-2.5,pz=MountainJourney.ROUTE[i][1],py=MountainWorld.ground(px,pz);
            cache(px+.35,py+.9,pz,1.5,()->{cylinder(px,py,pz,.12,1.8,.12,0x847258,6);box(px+.35,py+1.5,pz,.65,.19,.13,0x4697a2);});
        }
        double ty=MountainWorld.ground(15,-25);
        cache(15,ty+5.25,-25,6,()->{
            cylinder(15,ty,-25,2.3,1,2.3,0xb8b7a0,8);
            cylinder(15,ty+1,-25,1.35,7,1.1,0xe3d9b8,8);
            cylinder(15,ty+8,-25,2.1,.5,2.1,0xb2b5a2,8);
            cylinder(15,ty+8.5,-25,2.5,2,0,0x4697a2,8);
        });
        cache(-3,MountainWorld.ground(-3,14),14,3,()->{
            for(int i=0;i<8;i++){double a=i*Math.PI/4,x=-3+Math.cos(a),z=14+Math.sin(a);cylinder(x,MountainWorld.ground(x,z),z,.26,.25,.2,0xaba797,6);}
        });
        double archBase=MountainWorld.ground(ExpeditionBiome.RUIN_X+2,ExpeditionBiome.RUIN_Z)+1.7;
        cacheModel("ruin-arch",ExpeditionBiome.RUIN_X+2,archBase,ExpeditionBiome.RUIN_Z,2.8,0,0);
        for(double offset:new double[]{-2.2,2,6.2}){
            double x=ExpeditionBiome.RUIN_X+offset,baseY=MountainWorld.ground(x,ExpeditionBiome.RUIN_Z)-.05;
            cacheModel("ruin-column",x,baseY,ExpeditionBiome.RUIN_Z,archBase+1.3-baseY,0,.45);
        }
        cacheModel("ruin-shrine",ExpeditionBiome.RUIN_X+6,MountainWorld.ground(ExpeditionBiome.RUIN_X+6,ExpeditionBiome.RUIN_Z-6),ExpeditionBiome.RUIN_Z-6,2.3,-25,0);
        cacheModel("wood-bridge",ExpeditionBiome.BRIDGE_X,ExpeditionBiome.BRIDGE_BASE,ExpeditionBiome.BRIDGE_Z,ExpeditionBiome.BRIDGE_HEIGHT,0,0);
        cacheModel("coast-rock",ExpeditionBiome.FALL_X-1.8,MountainWorld.ground(ExpeditionBiome.FALL_X-1.8,ExpeditionBiome.FALL_Z-2.4),ExpeditionBiome.FALL_Z-2.4,5.7,30,3.2);
        for(PlanetTerrain.Prop p:w.lakeProps)cacheModel(p.model,p.x,ExpeditionBiome.propBase(p.model,p.x,p.z,p.height),p.z,p.height,p.angle,p.model.equals("coast-rock")?p.r:0);
        for(int i=0;i<32;i++){
            double x=-42+(i*13%84),z=-36+(i*23%72);
            if(!GrassGround.accepts(w,x,z)||MountainVillage.clearing(x,z))continue;
            cacheModel(i%4==0?"meadow-bush":"meadow-bloom",x,MountainWorld.ground(x,z),z,i%4==0?.65:.16,i*43,0);
        }
        meadowGrass(w);
        for(int i=0;i<95;i++){
            double x=-44+i*19%88,z=-42+i*31%84;
            if(Math.abs(x-MountainWorld.pathX(z))<2||Math.hypot(x,z-12)<4||MountainVillage.clearing(x,z))continue;
            cacheModel(i%9==0?"mushrooms":i%4==0?"flowers":"grass",x,MountainWorld.ground(x,z),z,i%9==0?.45:i%4==0?.18:.55,i*67,i%9==0?.35:i%4==0?0:.7);
        }
    }

    private static void color(int c){glColor3d((c>>16&255)/255.,(c>>8&255)/255.,(c&255)/255.);}
    private static void tri(double ax,double ay,double az,double bx,double by,double bz,double cx,double cy,double cz,int c){
        glBegin(GL_TRIANGLES);emitTri(ax,ay,az,bx,by,bz,cx,cy,cz,c);glEnd();
    }
    private static void emitTri(double ax,double ay,double az,double bx,double by,double bz,double cx,double cy,double cz,int c){
        double ux=bx-ax,uy=by-ay,uz=bz-az,vx=cx-ax,vy=cy-ay,vz=cz-az;
        color(c);glNormal3d(uy*vz-uz*vy,uz*vx-ux*vz,ux*vy-uy*vx);
        glTexCoord2d(ax/5,az/5);glVertex3d(ax,ay,az);glTexCoord2d(bx/5,bz/5);glVertex3d(bx,by,bz);glTexCoord2d(cx/5,cz/5);glVertex3d(cx,cy,cz);
    }
    private static void cylinder(double x,double y,double z,double bottom,double h,double top,int c,int sides){
        for(int i=0;i<sides;i++){
            double a=i*Math.PI*2/sides,b=(i+1)*Math.PI*2/sides;
            double ax=x+Math.cos(a)*bottom,az=z+Math.sin(a)*bottom,bx=x+Math.cos(b)*bottom,bz=z+Math.sin(b)*bottom;
            double cx=x+Math.cos(a)*top,cz=z+Math.sin(a)*top,dx=x+Math.cos(b)*top,dz=z+Math.sin(b)*top;
            tri(ax,y,az,cx,y+h,cz,bx,y,bz,c);tri(bx,y,bz,cx,y+h,cz,dx,y+h,dz,c);
            tri(x,y+h,z,dx,y+h,dz,cx,y+h,cz,c);
        }
    }
    private static void box(double x,double y,double z,double a,double b,double c,int tint){
        double[][] p={{x-a,y-b,z-c},{x+a,y-b,z-c},{x+a,y+b,z-c},{x-a,y+b,z-c},{x-a,y-b,z+c},{x+a,y-b,z+c},{x+a,y+b,z+c},{x-a,y+b,z+c}};
        int[][] faces={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}};
        for(int[] f:faces){double[] u=p[f[0]],v=p[f[1]],w=p[f[2]],t=p[f[3]];tri(u[0],u[1],u[2],v[0],v[1],v[2],w[0],w[1],w[2],tint);tri(u[0],u[1],u[2],w[0],w[1],w[2],t[0],t[1],t[2],tint);}
    }
    @Override public void close(){
        if(window!=0){
            glfwMakeContextCurrent(window);
            for(StaticDraw draw:terrain.values())glDeleteLists(draw.id,1);terrain.clear();terrainAnchor=null;clearWater();
            for(StaticDraw draw:scene)glDeleteLists(draw.id,1);scene.clear();if(art!=null)art.close();if(depth!=0)glDeleteRenderbuffers(depth);if(color!=0)glDeleteTextures(color);if(fbo!=0)glDeleteFramebuffers(fbo);
            GL.setCapabilities(null);glfwDestroyWindow(window);window=0;
        }
        glfwTerminate();if(errors!=null){glfwSetErrorCallback(null);errors.free();errors=null;}
    }
}
