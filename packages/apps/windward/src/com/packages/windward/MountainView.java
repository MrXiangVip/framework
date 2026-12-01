package com.packages.windward;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.os.Handler;
import com.android.view.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/** Worker owns simulation and GL; UI only sees completed, immutable frame images. */
public final class MountainView extends View implements AutoCloseable {
    private final MountainWorld world=new MountainWorld();
    private final MountainCamera camera=new MountainCamera();
    private final MountainInput input=new MountainInput();
    private final ConcurrentLinkedQueue<Runnable> commands=new ConcurrentLinkedQueue<>();
    private final AtomicBoolean pending=new AtomicBoolean();
    private volatile boolean closed;
    private volatile Frame frame;
    private volatile String error="";
    private Thread worker;
    private PlanetPlay planets;
    private int state,lastX,lastY;
    private boolean dragging;
    private int dragButton;
    private final Handler ui=new Handler(m->{pending.set(false);if(!closed)invalidate();return true;});
    static final class Frame {
        final BufferedImage image;
        final boolean paused,nearRune,runeRead,climbing,gliding,swimming,globe,markerBehind;
        final double markerY,markerAngle;
        final String heading;
        final double x,z,y,time,renderMs,targetDistance,stamina;
        final int terrainPatches;
        final String device,objective,notice,traversalHint,enemyState,region;
        final int health,enemyHealth;
        final boolean enemyNearby,attacking,dodging,complete,summaryOpen,pushing,powered,treasure;
        final double completedAt,stoneZ;
        final String planetHeading,planetControls,planetStatus;
        Frame(BufferedImage i,MountainWorld w,double ms,String d,int patches,MountainCamera camera,PlanetPlay planets){
            planetHeading=planets==null?"":planets.heading();planetControls=planets==null?"":planets.controls();planetStatus=planets==null?"":planets.companions();
            globe=camera.globe;markerY=camera.markerY(w);markerBehind=camera.markerBehind(w);
            markerAngle=camera.markerAngle(w);heading=MountainCamera.heading(w.facing);
            terrainPatches=patches;
            image=i;paused=w.paused;x=w.x;z=w.z;y=w.y;time=w.time;renderMs=ms;device=d;
            region=MountainPlanet.region(w.x,w.z);
            swimming=w.swimming();
            complete=w.journey.complete;summaryOpen=w.journey.summaryOpen;completedAt=w.journey.completedAt;treasure=w.journey.treasure;
            pushing=w.puzzle.pushing;powered=w.puzzle.powered;stoneZ=w.puzzle.stoneZ;
            health=w.combat.health;enemyHealth=w.combat.enemyHealth;enemyState=w.combat.state.name();
            enemyNearby=Math.hypot(w.x-w.combat.x,w.z-w.combat.z)<10;
            attacking=w.combat.attackTime>=0;dodging=w.combat.dodgeTime>=0;
            objective=w.journey.objective(w);notice=w.time<w.journey.noticeUntil?w.journey.notice:"";
            nearRune=w.journey.nearRune(w);runeRead=w.journey.runeRead;climbing=w.climbing;gliding=w.gliding;stamina=w.stamina;
            traversalHint=hint(w);targetDistance=MountainPlanet.distance(w.x,w.z,w.journey.guideX(w),w.journey.guideZ(w));
        }
        private static String hint(MountainWorld w){
            if(w.boat.active)return String.format(java.util.Locale.ROOT,"航行 %.1f m/s · W/S 前进/倒退 · A/D 转向 · Shift 加速 · E 收起",Math.abs(w.boat.speed));
            if(w.swimming())return w.moving?"游泳中 · 方向键划水  Shift 加速 · E 放下折叠艇":"踩水中 · 方向键游泳  Shift 加速 · E 放下折叠艇";
            String puzzle=w.puzzle.hint(w);if(!puzzle.isEmpty())return puzzle;
            if(w.climbing)return "攀爬中 · W/S 上下  A/D 横移  E 松手";
            if(w.gliding)return "滑翔中 · 方向键控制  空格收起";
            if(w.journey.nearWell(w))return "E 汲取井水 · 恢复体力";
            if(Math.hypot(w.x+3,w.z-17)<5)return "西侧小路 → 风栖林村 · 木料工坊与果园";
            if(w.journey.nearCache(w))return w.journey.treasure?"遗物已收集":"E 打开遗物匣";
            return MountainTraversal.nearFace(w)?"E 抓住浅色岩面 · W 向上攀爬":"";
        }
    }
    public MountainView(Context context){super(context);setFocusable(true);}
    private void start(){
        if(worker!=null||closed)return;
        worker=new Thread(()->{
            MountainRenderer renderer=new MountainRenderer();
            MountainAmbience ambience=null;
            try{
                if(!Boolean.getBoolean("framework.windward.disableNetwork"))try{planets=new PlanetPlay(world);}catch(Exception e){System.err.println("Windward planet service unavailable: "+e.getMessage());}
                renderer.open(world);
                try{ambience=new MountainAmbience(new MountainAssets(MountainView.class.getClassLoader()));ambience.update(world);ambience.start();}
                catch(Exception unavailable){System.err.println("Windward ambient audio unavailable: "+unavailable.getMessage());}
                long last=System.nanoTime();double accumulated=0;
                while(!closed&&!Thread.currentThread().isInterrupted()){
                    long begin=System.nanoTime();double dt=Math.min(.2,(begin-last)/1e9);last=begin;
                    Runnable command;while((command=commands.poll())!=null)command.run();
                    if(planets!=null&&planets.update(state,camera)){camera.reset();renderer.reload(world);}
                    if(world.paused||world.journey.summaryOpen||(planets!=null&&planets.hostPaused))accumulated=0;
                    else{
                        accumulated+=dt;
                        while(accumulated>=MountainWorld.STEP){
                            world.step(((state&8)!=0?1:0)-((state&4)!=0?1:0),((state&1)!=0?1:0)-((state&2)!=0?1:0),(state&16)!=0,camera.yaw);
                            camera.transport(world);
                            if(planets!=null)planets.fixedStep();
                            accumulated-=MountainWorld.STEP;
                        }
                    }
                    if(ambience!=null)ambience.update(world);
                    long renderBegin=System.nanoTime();BufferedImage image=renderer.render(world,camera,planets==null?java.util.Collections.emptyList():planets.remoteWorlds());
                    frame=new Frame(image,world,(System.nanoTime()-renderBegin)/1e6,renderer.device,renderer.terrainSize(),camera,planets);
                    if(pending.compareAndSet(false,true))ui.sendMessage(ui.obtainMessage(0,null));
                    LockSupport.parkNanos(Math.max(0,(world.paused?100000000L:16666667L)-(System.nanoTime()-begin)));
                }
            }catch(Throwable failure){error="场景启动失败："+failure;failure.printStackTrace();ui.sendMessage(ui.obtainMessage(0,null));}
            finally{if(planets!=null)planets.close();if(ambience!=null)ambience.close();renderer.close();}
        },"windward-render");worker.setDaemon(true);worker.start();
    }
    private void queue(Runnable command){if(closed)return;commands.add(command);if(worker!=null)LockSupport.unpark(worker);}
    private void updateKeys(){final int next=input.state();queue(()->state=next);}
    public void pause(){input.clear();dragging=false;queue(()->{state=0;world.paused=true;});}
    @Override protected void onFocusChanged(boolean focused){if(!focused)pause();}
    @Override public void close(){closed=true;input.clear();commands.clear();if(worker!=null)worker.interrupt();}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(resolveSize(1200,w),resolveSize(800,h));}
    @Override protected void onDraw(Canvas canvas){
        start();canvas.drawColor(0xff203f42);
        int width=getWidth(),height=getHeight();double scale=Math.min(width/1200.,height/800.);
        int ox=(int)((width-1200*scale)/2),oy=(int)((height-800*scale)/2);
        Frame f=frame;
        if(f!=null)canvas.drawImage(f.image,ox,oy,(int)(1200*scale),(int)(800*scale));
        canvas.save();canvas.translate(ox,oy);
        if(f!=null&&f.globe){
            int my=(int)(MountainCamera.clamp(f.markerY,.07,.80)*800);
            int color=f.markerBehind?0xff8dd5ff:0xffffca55;
            panel(canvas,scale,594,my-6,12,12,0xff17333d);
            panel(canvas,scale,597,my-3,6,6,color);
            panel(canvas,scale,599,my-31,2,24,color);
            double ax=Math.cos(f.markerAngle),ay=Math.sin(f.markerAngle);
            int tipX=600+(int)(ax*29),tipY=my+(int)(ay*29);
            markerLine(canvas,scale,600,my,tipX,tipY,color);
            markerLine(canvas,scale,tipX,tipY,tipX-(int)(ax*10-ay*6),tipY-(int)(ay*10+ax*6),color);
            markerLine(canvas,scale,tipX,tipY,tipX-(int)(ax*10+ay*6),tipY-(int)(ay*10-ax*6),color);
            panel(canvas,scale,640,my-51,250,58,0xed17333d);
            text(canvas,scale,"人物位置"+(f.markerY<.07||f.markerY>.80?"（屏幕外）":f.markerBehind?"（球体背面）":" · 你在这里"),650,my-29,16,color);
            text(canvas,scale,"朝向："+f.heading+" · 箭头表示面向",650,my-7,14,color);
        }
        if(f!=null&&!f.planetHeading.isEmpty()){
            panel(canvas,scale,460,24,450,102,0xe6234140);
            text(canvas,scale,f.planetHeading,476,52,17,0xffffedbd);
            text(canvas,scale,shortPlanetText(f.planetControls,32),476,80,14,0xffe4ead7);
            text(canvas,scale,shortPlanetText(f.planetStatus,32),476,108,13,0xffb9d3c4);
        }
        // HUD uses window-scaled positions and text so resized windows remain usable.
        panel(canvas,scale,24,24,420,102,0xe6234140);
        text(canvas,scale,"风起山野",44,64,28,0xffffedbd);
        text(canvas,scale,f==null?"山谷初行 · 寻找远处的风塔":f.objective,44,98,16,0xffd7e6d6);
        panel(canvas,scale,24,696,1152,80,0xe6234140);
        text(canvas,scale,f!=null&&f.globe?"地球模式 · 按住鼠标左键或右键拖动旋转    滚轮 缩放    G 返回人物视角":"WASD / 方向键 移动    Shift 奔跑    空格 跳跃    按住鼠标右键 转动镜头    滚轮 缩放",44,726,17,0xfff2edda);
        text(canvas,scale,f!=null&&f.globe?"箭头 人物朝向    金色 人物位置    蓝色 人物位于球体背面    Esc 暂停    R 重开":"J / 左键 攻击    K 闪避    E 互动 / 攀爬    空中空格 滑翔    G 星球视角    Esc 暂停    R 重开",44,754,15,0xffb9d3c4);
        if(f==null)text(canvas,scale,error.isEmpty()?"正在打开山谷…":error,44,180,20,0xffffedbd);
        else{
            panel(canvas,scale,932,24,244,76,0xd9234140);
            text(canvas,scale,f.region+" · 1 km",948,55,18,0xffe4ead7);
            text(canvas,scale,String.format(java.util.Locale.ROOT,"%s · 目标 %.0f m",DayNight.clock(f.time,f.x),f.targetDistance),948,81,14,0xffb9d3c4);
            text(canvas,scale,String.format(java.util.Locale.ROOT,"经度 %.1f°  纬度 %.1f°",Math.toDegrees(f.x/MountainPlanet.RADIUS),-Math.toDegrees(f.z/MountainPlanet.RADIUS)),948,121,13,0xffe4ead7);
            if(Boolean.getBoolean("framework.windward.profile"))text(canvas,scale,String.format(java.util.Locale.ROOT,"GL / 读回 %.1f ms",f.renderMs),948,146,14,0xffe4ead7);
            if(!f.notice.isEmpty()){panel(canvas,scale,260,154,680,58,0xe6234140);text(canvas,scale,f.notice,280,191,18,0xffffedbd);}
            panel(canvas,scale,24,144,196,38,0xd9234140);text(canvas,scale,String.format(java.util.Locale.ROOT,"体力 %.0f / 100",f.stamina),40,170,17,0xffffedbd);
            if(!f.traversalHint.isEmpty()&&!f.paused){panel(canvas,scale,320,610,560,48,0xe6234140);text(canvas,scale,f.traversalHint,340,642,18,0xffffedbd);}
            else if(f.nearRune&&!f.paused){panel(canvas,scale,420,610,360,48,0xe6234140);text(canvas,scale,f.runeRead?"E 重读古老符文":"E 阅读古老符文",455,642,20,0xffffedbd);}
            panel(canvas,scale,24,190,196,38,0xd9234140);text(canvas,scale,"生命 "+f.health+" / 100",40,216,17,0xffffd0b8);
            if(f.enemyNearby&&f.enemyHealth>0){panel(canvas,scale,780,244,396,68,0xe6234140);text(canvas,scale,"山谷守卫  "+f.enemyHealth+" / 3",800,272,19,0xffffd0b8);text(canvas,scale,f.enemyState.equals("WINDUP")?"即将挥击！K 闪避":"J / 鼠标左键 攻击    K 闪避",800,298,16,0xffffedbd);}
            if(f.summaryOpen){
                panel(canvas,scale,300,260,600,270,0xf0234140);text(canvas,scale,"山谷初行 · 完成",420,318,32,0xffffedbd);
                text(canvas,scale,"守卫已平息 · 风塔已苏醒",398,363,23,0xffe4ead7);
                text(canvas,scale,String.format(java.util.Locale.ROOT,"旅程用时 %d:%02d   隐藏遗物 %s",(int)f.completedAt/60,(int)f.completedAt%60,f.treasure?"1 / 1":"0 / 1"),388,408,20,0xffe4ead7);
                text(canvas,scale,"Enter 继续探索    R 重新出发",392,474,20,0xffffedbd);
            }
            else if(f.health<=0){panel(canvas,scale,390,290,420,152,0xf0234140);text(canvas,scale,"暂时力竭",500,345,32,0xffffd0b8);text(canvas,scale,"按 R 重新出发",500,395,20,0xffe4ead7);}
            else if(f.paused){panel(canvas,scale,390,290,420,152,0xf0234140);text(canvas,scale,"山风暂歇",500,345,32,0xffffedbd);text(canvas,scale,"按 Enter 或 Esc 继续探索",455,395,20,0xffe4ead7);}
            if(!error.isEmpty())text(canvas,scale,error,44,180,18,0xffffb8a0);
        }
        canvas.restore();
    }
    private static String shortPlanetText(String text,int limit){return text.codePointCount(0,text.length())<=limit?text:text.substring(0,text.offsetByCodePoints(0,limit-1))+"…";}
    private static void markerLine(Canvas c,double s,int x,int y,int tx,int ty,int color){
        int steps=Math.max(Math.abs(tx-x),Math.abs(ty-y));
        for(int i=0;i<=steps;i++)panel(c,s,x+(tx-x)*i/Math.max(1,steps)-1,y+(ty-y)*i/Math.max(1,steps)-1,3,3,color);
    }
    private static void panel(Canvas c,double s,int x,int y,int w,int h,int color){c.fillRect((int)(x*s),(int)(y*s),(int)(w*s),(int)(h*s),color);}
    private static void text(Canvas c,double s,String value,int x,int y,int size,int color){c.drawText(value,(int)(x*s),(int)(y*s),Math.max(10,(int)(size*s)),color);}
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(event.getType()==KeyEvent.TEXT)return false;
        int key=MountainInput.normalize(event.getValue());
        if(event.getType()==KeyEvent.UP){input.release(key);updateKeys();return true;}
        if(event.getType()!=KeyEvent.DOWN)return false;
        if(!input.press(key))return true;
        if(key==KeyEvent.ESCAPE||key==KeyEvent.ENTER){input.clear();input.press(key);queue(()->{state=0;if(key==KeyEvent.ENTER&&world.journey.summaryOpen){world.journey.summaryOpen=false;world.paused=false;}else world.paused=!world.paused;});}
        else if(key=='h')queue(()->{if(planets!=null)planets.toggleOpen();});
        else if(key=='y'||key=='u')queue(()->{if(planets!=null)planets.approve(key=='y');});
        else if(key=='b')queue(()->{state=0;if(planets!=null)planets.returnHome("");});
        else if(key=='g')queue(()->camera.globe=!camera.globe);
        else if(key=='r'){input.clear();input.press(key);queue(()->{state=0;if(planets!=null)planets.reset();else world.reset();camera.reset();});}
        else if(key==' ')queue(()->{if(planets!=null)planets.jump();world.jump();});
        else if(key=='j')queue(()->world.combat.attack(world));
        else if(key=='k')queue(()->world.combat.dodge(world,((state&8)!=0?1:0)-((state&4)!=0?1:0),((state&1)!=0?1:0)-((state&2)!=0?1:0),camera.yaw));
        else if(key=='e')queue(()->{if(planets!=null)planets.interact();world.interact();});
        updateKeys();return true;
    }
    @Override protected boolean onTouchEvent(MotionEvent event){
        if(event.getAction()==MotionEvent.ACTION_CANCEL){pause();return true;}
        if(event.getAction()==MotionEvent.ACTION_DOWN){requestFocus();lastX=event.getX();lastY=event.getY();dragButton=event.getButton();dragging=dragButton==3||dragButton==1;if(dragButton==1)queue(()->{if(!camera.globe)world.combat.attack(world);});return true;}
        if(event.getAction()==MotionEvent.ACTION_UP){dragging=false;return true;}
        if(event.getAction()==MotionEvent.ACTION_MOVE&&dragging){
            double scale=Math.max(.1,Math.min(getWidth()/1200.,getHeight()/800.));
            final int button=dragButton;
            final double dx=(event.getX()-lastX)/scale,dy=(event.getY()-lastY)/scale;lastX=event.getX();lastY=event.getY();
            queue(()->{if(!world.paused&&(button==3||camera.globe))camera.orbit(dx,dy);});return true;
        }
        if(event.getAction()==MotionEvent.ACTION_SCROLL){final int delta=event.getScrollDelta();queue(()->{if(!world.paused)camera.zoom(delta);});return true;}
        return true;
    }
}
