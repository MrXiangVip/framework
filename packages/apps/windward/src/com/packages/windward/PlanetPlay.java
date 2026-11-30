package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Render-thread coordinator for local saves, MQChat signalling, hosting and visiting. */
final class PlanetPlay implements AutoCloseable {
    private final MountainWorld world;private final Path root,bridgeDirectory;private final String game=UUID.randomUUID().toString();
    private final ScheduledExecutorService ipc=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"windward-mqchat-link");t.setDaemon(true);return t;});
    private final ConcurrentLinkedQueue<Runnable> events=new ConcurrentLinkedQueue<>();private final Map<String,PlanetPlayer> poses=new LinkedHashMap<>();
    private final LinkedHashSet<String> handledTickets=new LinkedHashSet<>();
    private PlanetSave own;private String identity,name="我",socialOwner="";private PlanetHost host;private PlanetClient client;private String[][] requests=new String[0][];
    private boolean online,opening,reload,saveHealthy=true,closed;private long bridgeSeen=System.nanoTime(),lastSave=System.nanoTime(),lastFrame=System.nanoTime(),jump,interact;private String[] consumedSnapshot;
    String status="启动 MQCHAT 后可开放星球";boolean hostPaused;
    PlanetPlay(MountainWorld world)throws Exception{
        this.world=world;root=Paths.get(System.getProperty("framework.windward.dataDir",Paths.get(System.getProperty("user.home"),".windward").toString()));bridgeDirectory=PlanetLink.directory();
        Path account=root.resolve("local-account.properties");Properties p=new Properties();if(Files.exists(account))try(InputStream in=Files.newInputStream(account)){p.load(in);}
        identity=p.getProperty("uuid",UUID.randomUUID().toString());UUID.fromString(identity);p.setProperty("uuid",identity);PlanetLink.atomicProperties(account,p);own=new PlanetSave(root,identity);loadHome();
        ipc.scheduleWithFixedDelay(()->{if(closed)return;try{String[] reply=PlanetLink.call(bridgeDirectory,"POLL",game);events.add(()->social(reply));}catch(IOException e){/* Offline play remains available. Stale authority is closed by update. */}},0,500,TimeUnit.MILLISECONDS);
    }
    private void async(String[] command,Runnable success,Runnable failure){
        if(closed)return;ipc.execute(()->{try{PlanetLink.call(bridgeDirectory,command);events.add(success);}catch(IOException e){events.add(()->{status=e.getMessage();failure.run();});}});
    }
    private void social(String[] s){try{
        if(s.length!=8)throw new IOException("MQCHAT 星球桥接版本不匹配");bridgeSeen=System.nanoTime();UUID.fromString(s[0]);online=Boolean.parseBoolean(s[2]);name=s[1];
        if(!s[0].equals(identity)){
            if(client!=null)returnHome("账号已切换，返回自己的星球");stopHost();saveHome();identity=s[0];Properties active=new Properties();active.setProperty("uuid",identity);PlanetLink.atomicProperties(root.resolve("local-account.properties"),active);own=new PlanetSave(root,identity);loadHome();poses.clear();reload=true;
        }
        Set<String> friends=new HashSet<>(Arrays.asList(PlanetLink.unpack(s[7])));
        if(host!=null){host.retainFriends(friends);if(!opening&&(!online||!Boolean.parseBoolean(s[3])))stopHost();}
        if(client!=null&&(!online||!friends.contains(socialOwner)))returnHome("好友关系或 MQCHAT 连接已失效，已返回自己的星球");
        String[] pending=PlanetLink.unpack(s[4]);if(pending.length>8)throw new IOException("申请数量超限");List<String[]> valid=new ArrayList<>();for(String encoded:pending){String[] request=PlanetLink.unpack(encoded);if(request.length==4&&Long.parseLong(request[3])>System.currentTimeMillis())valid.add(request);}requests=valid.toArray(new String[0][]);
        if(!s[5].isEmpty()){
            String[] t=PlanetLink.unpack(s[5]);if(t.length!=10||!t[9].equals(identity)||!friends.contains(t[8])||!t[0].equals(PlanetLink.planet(t[8]))||!t[1].equals(Long.toString(PlanetLink.seed(t[8])))||!t[2].equals(PlanetLink.VERSION)||Long.parseLong(t[7])<System.currentTimeMillis())throw new IOException("星球访问凭证已失效");
            if(handledTickets.add(t[5])){while(handledTickets.size()>32)handledTickets.remove(handledTickets.iterator().next());visit(t);}
            async(new String[]{"TAKEN",game,t[5]},()->{},()->{});
        }
    }catch(Exception e){status="星球连接信息无效："+e.getMessage();}}
    private void loadHome(){try{own.load(world);saveHealthy=true;}catch(IOException e){saveHealthy=false;status="读取星球存档失败，原文件保留："+e.getMessage();}}
    private void saveHome(){if(world.visitor||!saveHealthy)return;try{own.save(world);}catch(IOException e){status="星球保存失败："+e.getMessage();}}
    void toggleOpen(){
        if(client!=null){status="请先按 B 返回自己的星球，再开放访问";return;}
        if(host!=null){stopHost();async(new String[]{"CLOSE",game},()->{},()->{});status="星球已关闭，访客已断开";return;}
        if(!online){status="请先打开并连接 MQCHAT，再按 H 开放星球";return;}
        try{host=new PlanetHost(identity,name,own);host.publish(world);opening=true;PlanetHost created=host;status="正在开放星球…";
            async(new String[]{"OPEN",game,own.id,Long.toString(own.seed),Integer.toString(host.port()),host.addresses,PlanetLink.VERSION},()->{if(host==created){opening=false;status="星球已开放 · 在 MQCHAT 好友聊天页申请访问";}},()->{if(host==created)stopHost();});
        }catch(IOException e){status="无法开放星球："+e.getMessage();stopHost();}
    }
    void approve(boolean accept){
        if(host==null||requests.length==0){status="当前没有待处理的好友申请";return;}String[] request=requests[0];requests=Arrays.copyOfRange(requests,1,requests.length);
        if(!accept){async(new String[]{"DENY",game,request[0]},()->{status="已拒绝访问申请";},()->{});return;}
        try{PlanetHost current=host;String[] ticket=current.issue(request[1],request[2]);async(new String[]{"APPROVE",game,request[0],PlanetLink.pack(ticket)},()->{status="已同意 "+request[2]+"，等待好友连接";},()->current.revoke(ticket[5]));}catch(RuntimeException e){status=e.getMessage();}
    }
    private void visit(String[] ticket){
        if(client!=null)returnHome("");saveHome();stopHost();async(new String[]{"CLOSE",game},()->{},()->{});
        socialOwner=ticket[8];MountainPlanet.seed=Long.parseLong(ticket[1]);world.terrain.clear();world.reset();world.visitor=true;world.combat.enemyHealth=0;world.combat.state=MountainCombat.State.DEFEATED;
        poses.clear();consumedSnapshot=null;jump=interact=0;hostPaused=false;client=new PlanetClient(ticket);client.start();reload=true;status="正在连接好友星球…";
    }
    void returnHome(String message){
        if(client==null){status="当前就在自己的星球";return;}client.close();client=null;socialOwner="";poses.clear();consumedSnapshot=null;hostPaused=false;loadHome();reload=true;status=message.isEmpty()?"已返回自己的星球":message;
    }
    private void stopHost(){if(host!=null){host.close();host=null;}opening=false;requests=new String[0][];if(client==null)poses.clear();}
    void reset(){if(client!=null){returnHome("");return;}stopHost();async(new String[]{"CLOSE",game},()->{},()->{});world.reset();saveHealthy=true;saveHome();}
    void jump(){if(client!=null)jump++;}
    void interact(){if(client!=null)interact++;}
    void fixedStep(){if(host!=null)host.tick(world);}
    boolean visiting(){return client!=null;}
    private void acceptPoses(List<String> encoded)throws IOException{
        Set<String> current=new HashSet<>();for(String value:encoded){PlanetPlayer incoming=new PlanetPlayer(value);current.add(incoming.id);PlanetPlayer existing=poses.get(incoming.id);if(existing==null)poses.put(incoming.id,incoming);else existing.target(incoming);}poses.keySet().retainAll(current);
    }
    boolean update(int keys,MountainCamera camera){
        long now=System.nanoTime();double dt=Math.min(.2,(now-lastFrame)/1e9);lastFrame=now;Runnable action;while((action=events.poll())!=null)action.run();
        if(now-bridgeSeen>6000000000L){online=false;if(host!=null){stopHost();status="MQCHAT 已断开，星球访问已关闭";}if(client!=null)returnHome("MQCHAT 已断开，已返回自己的星球");}
        try{
            if(host!=null){host.publish(world);acceptPoses(host.poses());}
            if(client!=null){
                client.input(keys,camera.yaw,jump,interact,world.paused||hostPaused);
                if(!client.failure.isEmpty())returnHome(client.failure+" · 已返回自己的星球");
                else if(client.snapshot!=null&&client.snapshot!=consumedSnapshot){
                    String[] packet=client.snapshot;String[] players=PlanetLink.unpack(packet[4]);if(players.length>5)throw new IOException("访客人数超限");acceptPoses(Arrays.asList(players));
                    PlanetPlayer self=poses.get(identity);if(self==null)throw new IOException("服务器缺少本人的状态");self.apply(world,true,.05);
                    String[] shared=PlanetLink.unpack(packet[5]);if(shared.length!=10)throw new IOException("世界状态版本不同");
                    world.time=PlanetWire.number(shared[0]);world.puzzle.stoneZ=PlanetWire.number(shared[1]);world.puzzle.powered=Boolean.parseBoolean(shared[2]);world.journey.complete=Boolean.parseBoolean(shared[3]);world.combat.enemyHealth=Integer.parseInt(shared[4]);world.combat.x=PlanetWire.number(shared[5]);world.combat.z=PlanetWire.number(shared[6]);world.combat.facing=PlanetWire.number(shared[7]);world.combat.state=MountainCombat.State.valueOf(shared[8]);hostPaused=Boolean.parseBoolean(shared[9]);consumedSnapshot=packet;
                    status=hostPaused?"主人已暂停 · 等待继续":"正在好友星球探索 · 按 B 返回自己的星球";
                }
            }
            for(PlanetPlayer player:poses.values())if(!player.id.equals(identity))player.advance(dt);
        }catch(Exception e){if(client!=null)returnHome("好友星球数据异常，已返回自己的星球");else status="同步失败："+e.getMessage();}
        if(now-lastSave>10000000000L){saveHome();lastSave=now;}
        boolean result=reload;reload=false;return result;
    }
    List<MountainWorld> remoteWorlds(){List<MountainWorld> result=new ArrayList<>();for(PlanetPlayer p:poses.values())if(!p.id.equals(identity)&&p.display!=null)result.add(p.display);return result;}
    String heading(){return client!=null?"好友星球 · 访客只读":host!=null?"我的星球 · 已开放 · "+host.guests()+" 位访客":"我的星球 · 未开放";}
    String controls(){return requests.length>0?requests[0][2]+" 申请访问 · Y 同意 / U 拒绝":"H 开放/关闭星球 · B 返回自己的星球";}
    String companions(){List<String> names=new ArrayList<>();for(PlanetPlayer p:poses.values())if(!p.id.equals(identity))names.add(p.name);return names.isEmpty()?status:"同行："+String.join("、",names);}
    @Override public void close(){if(closed)return;saveHome();closed=true;stopHost();if(client!=null)client.close();ipc.execute(()->{try{PlanetLink.call(bridgeDirectory,"DETACH",game);}catch(IOException ignored){}});ipc.shutdown();}
}
