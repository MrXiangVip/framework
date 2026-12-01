package com.packages.windward;

import com.android.net.PlanetLink;
import com.packages.mqchat.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;

/** Real isolated MQTT + loopback game sockets; no public broker or real contacts. */
public final class PlanetNetworkTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    interface Checked {boolean test()throws Exception;}
    static void await(Checked condition,String message)throws Exception{long end=System.nanoTime()+10000000000L;while(!condition.test()){if(System.nanoTime()>end)throw new AssertionError("Timeout: "+message);Thread.sleep(20);}}
    static String[] poll(Path directory,String game)throws Exception{return PlanetLink.call(directory,"POLL",game);}
    static void friend(PeerSession a,PeerSession b)throws Exception{
        b.addFriend(a.identity().uuid);await(()->a.store.contact(b.identity().uuid)!=null,"friend request");a.accept(b.identity().uuid);
        await(()->b.store.contact(a.identity().uuid)!=null&&b.store.contact(a.identity().uuid).state.equals("accepted"),"friend acceptance");
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("windward-network-");int port;try(ServerSocket free=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){port=free.getLocalPort();}
        Path config=temp.resolve("mosquitto.conf");Files.write(config,Arrays.asList("listener "+port+" 127.0.0.1","allow_anonymous true","persistence false"));
        Process broker=new ProcessBuilder("mosquitto","-c",config.toString()).redirectErrorStream(true).redirectOutput(temp.resolve("mqtt.log").toFile()).start();
        System.setProperty("framework.mqchat.host","127.0.0.1");System.setProperty("framework.mqchat.port",Integer.toString(port));System.setProperty("framework.mqchat.tls","false");System.setProperty("framework.windward.advertiseHost","127.0.0.1");
        Path aDir=temp.resolve("a"),bDir=temp.resolve("b"),cDir=temp.resolve("c");String ga=UUID.randomUUID().toString(),gb=UUID.randomUUID().toString();
        await(()->{try(Socket s=new Socket("127.0.0.1",port)){return true;}catch(IOException e){return false;}},"local MQTT startup");
        java.util.concurrent.ScheduledExecutorService keepalive=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        try(PeerSession a=new PeerSession(aDir.resolve("mqchat.sqlite"),()->{});PeerSession b=new PeerSession(bDir.resolve("mqchat.sqlite"),()->{});PeerSession stranger=new PeerSession(cDir.resolve("mqchat.sqlite"),()->{})){
            a.connect();b.connect();stranger.connect();await(()->a.connected()&&b.connected()&&stranger.connected(),"MQTT peers online");friend(a,b);
            check(a.planets!=null&&b.planets!=null,"Cross-process bridges start");
            try{stranger.planets.request(a.identity().uuid);throw new AssertionError("Nonfriend request must be rejected");}catch(IOException expected){}
            String[] base=poll(aDir,ga);check(base[0].equals(a.identity().uuid),"Bridge binds game to MQChat identity");
            try{poll(aDir,UUID.randomUUID().toString());throw new AssertionError("Duplicate game must not replace current session");}catch(IOException expected){}
            try(Socket s=new Socket("127.0.0.1",bridgePort(aDir))){s.setSoTimeout(1000);DataOutputStream out=new DataOutputStream(s.getOutputStream());out.writeUTF("wrong-secret");PlanetLink.write(out,"POLL",ga);try{check(s.getInputStream().read()==-1,"Bridge rejects unauthenticated local caller");}catch(SocketException expected){}}
            keepalive.scheduleAtFixedRate(()->{try{poll(aDir,ga);poll(bDir,gb);}catch(Exception ignored){}},0,500,java.util.concurrent.TimeUnit.MILLISECONDS);
            PlanetSave save=new PlanetSave(temp.resolve("saves"),a.identity().uuid);MountainWorld hostWorld=new MountainWorld();save.load(hostWorld);hostWorld.x=-32;hostWorld.z=30;hostWorld.y=hostWorld.floor();hostWorld.journey.villageFound=true;hostWorld.puzzle.powered=true;save.save(hostWorld);
            PlanetSave other=new PlanetSave(temp.resolve("saves"),b.identity().uuid);check(!save.id.equals(other.id)&&save.seed!=other.seed,"Each account owns a distinct persistent planet");
            try(PlanetHost host=new PlanetHost(a.identity().uuid,a.identity().name,save)){
                host.publish(hostWorld);PlanetLink.call(aDir,"OPEN",ga,save.id,Long.toString(save.seed),Integer.toString(host.port()),host.addresses,PlanetLink.VERSION);
                poll(bDir,gb);b.planets.request(a.identity().uuid);
                final String[][] request={null};await(()->{String[] s=poll(aDir,ga);String[] rows=PlanetLink.unpack(s[4]);if(rows.length==0)return false;request[0]=PlanetLink.unpack(rows[0]);return true;},"Host sees authenticated friend visit request");
                String[] issued=host.issue(b.identity().uuid,b.identity().name);PlanetLink.call(aDir,"APPROVE",ga,request[0][0],PlanetLink.pack(issued));
                final String[][] received={null};await(()->{String[] s=poll(bDir,gb);if(s[5].isEmpty())return false;received[0]=PlanetLink.unpack(s[5]);return true;},"Visitor receives encrypted grant");
                check(Arrays.equals(issued,received[0]),"Encrypted MQTT signalling preserves exact ticket");
                // Invalid proof must not consume an unused grant or establish a guest.
                String[] bad=issued.clone();bad[6]=PlanetLink.secret();try(PlanetClient wrong=new PlanetClient(bad)){wrong.start();await(()->!wrong.failure.isEmpty(),"Wrong ticket secret rejected");check(host.guests()==0,"Invalid proof never enters planet");}
                try(PlanetClient client=new PlanetClient(received[0])){
                    client.start();await(()->host.guests()==1,"Approved visitor connects");
                    tick(hostWorld,host,12);await(()->client.snapshot!=null&&PlanetLink.unpack(client.snapshot[4]).length==2,"Authoritative state arrives");String first=client.snapshot[4];
                    client.input(8,0,0,0,false);
                    for(int i=0;i<150;i++){tick(hostWorld,host,2);if(i%20==0){poll(aDir,ga);poll(bDir,gb);}Thread.sleep(5);}
                    String[] players=PlanetLink.unpack(client.snapshot[4]);check(players.length==2,"Host and visitor are present in same planet");
                    PlanetPlayer start=visitor(first,b.identity().uuid),moved=visitor(client.snapshot[4],b.identity().uuid);
                    check(MountainPlanet.distance(start.v[0],start.v[1],moved.v[0],moved.v[1])>1,"Authority applies movement inputs");
                    check(client.snapshot[2].equals(save.id)&&client.snapshot[3].equals(Long.toString(save.seed)),"Client receives host planet identity and seed");
                    try(PlanetClient replay=new PlanetClient(issued)){replay.start();await(()->!replay.failure.isEmpty(),"Used ticket rejected");check(host.guests()==1,"Replay cannot add or replace guest");}
                    if(args.length>0){MountainWorld renderGuest=new MountainWorld();moved.apply(renderGuest,false,0);MountainCamera camera=new MountainCamera();camera.yaw=.4;camera.distance=9;camera.pitch=.4;try(MountainRenderer renderer=new MountainRenderer()){renderer.open(hostWorld);ImageIO.write(renderer.render(hostWorld,camera,Arrays.asList(renderGuest)),"png",new File("out/windward-tests/planet-visit.png"));}}
                    host.retainFriends(Collections.emptySet());await(()->!client.failure.isEmpty(),"Revoking friend disconnects visitor");
                }
                String[] expired=host.issue(b.identity().uuid,b.identity().name);expired[7]=Long.toString(System.currentTimeMillis()-1);try(PlanetClient old=new PlanetClient(expired)){old.start();await(()->!old.failure.isEmpty(),"Expired grant rejected");}
                PlanetLink.call(aDir,"CLOSE",ga);b.planets.request(a.identity().uuid);await(()->b.planets.notice().contains("尚未开放"),"Closed planet rejects new visits");
            }
            MountainWorld readonly=new MountainWorld();readonly.visitor=true;readonly.x=MountainPuzzle.X;readonly.z=MountainPuzzle.START_Z+1.5;readonly.y=readonly.floor();readonly.interact();readonly.combat.attack(readonly);check(!readonly.puzzle.pushing&&readonly.combat.attackTime<0,"Guest cannot push stones or attack");
            try{save.save(readonly);throw new AssertionError("Guest must never overwrite owner save");}catch(IOException expected){}
            MountainWorld restored=new MountainWorld();save.load(restored);check(restored.x==-32&&restored.z==30&&restored.journey.villageFound&&restored.puzzle.powered,"Owner state persists independently of visits");
            keepalive.shutdownNow();
            PlanetLink.call(aDir,"DETACH",ga);PlanetLink.call(bDir,"DETACH",gb);
            System.setProperty("framework.mqchat.dataDir",bDir.toString());System.setProperty("framework.windward.dataDir",temp.resolve("coordinator").toString());
            MountainWorld local=new MountainWorld();try(PlanetPlay play=new PlanetPlay(local)){
                MountainCamera camera=new MountainCamera();
                await(()->{play.update(0,camera);return play.heading().contains("未开放")&&accountOwner(temp.resolve("coordinator/local-account.properties")).equals(b.identity().uuid);},"Game binds MQChat identity and persists previous home");
                local.x=11;local.z=6;local.y=local.floor();
                try(PlanetHost again=new PlanetHost(a.identity().uuid,a.identity().name,save)){
                    MountainPlanet.seed=save.seed;restored.x=450;restored.z=-240;restored.y=restored.floor();again.publish(restored);
                    PlanetLink.call(aDir,"OPEN",ga,save.id,Long.toString(save.seed),Integer.toString(again.port()),again.addresses,PlanetLink.VERSION);
                    b.planets.request(a.identity().uuid);
                    approveNext(aDir,ga,again,b);
                    await(()->{poll(aDir,ga);tick(restored,again,6);play.update(0,camera);if(!play.visiting()&&play.status.contains("返回"))throw new AssertionError(play.status);return play.visiting()&&!play.remoteWorlds().isEmpty();},"Game automatically enters approved friend planet and shows host");
                    check(local.visitor&&MountainPlanet.seed==save.seed,"Visit switches active world and seed");
                    play.interact();
                    await(()->{poll(aDir,ga);tick(restored,again,6);play.update(0,camera);return local.boat.active;},"Host authorizes guest personal boat launch and syncs boat mode");
                    double seaX=local.x,seaZ=local.z;
                    await(()->{poll(aDir,ga);tick(restored,again,6);play.update(1,camera);return MountainPlanet.distance(seaX,seaZ,local.x,local.z)>.5;},"Guest boat movement is host authoritative");
                    play.returnHome("");check(!local.visitor&&Math.abs(local.x-11)<1e-9&&Math.abs(local.z-6)<1e-9,"Return restores own saved position, not friend's position");
                    b.planets.request(a.identity().uuid);approveNext(aDir,ga,again,b);
                    await(()->{poll(aDir,ga);tick(restored,again,6);play.update(0,camera);return play.visiting()&&!play.remoteWorlds().isEmpty();},"Second approved visit");
                    again.close();
                    await(()->{play.update(0,camera);return !play.visiting();},"Host shutdown returns visitor home");
                    check(!local.visitor&&Math.abs(local.x-11)<1e-9,"Disconnected visitor cannot overwrite home save");
                    PlanetLink.call(aDir,"CLOSE",ga);
                }
            }
            // Restart restores the last MQChat-bound identity, without depending on a public account service.
            Properties account=new Properties();try(InputStream in=Files.newInputStream(temp.resolve("coordinator/local-account.properties"))){account.load(in);}check(account.getProperty("uuid").equals(b.identity().uuid),"Restart preserves account-to-planet binding");
            try{PlanetHost.validateInput(new String[]{"INPUT","8","NaN","0","0","0","0"});throw new AssertionError("Nonfinite inputs rejected");}catch(IOException expected){}
            check(Files.exists(save.path),"Owner save remains intact");
            System.out.println("PASS: real MQTT friendship, private bridge/authentication, approval, encrypted game channel, authoritative movement, replay/expiry, revocation, read-only guest and persistent owner planet");
        }finally{keepalive.shutdownNow();broker.destroy();broker.waitFor(3,java.util.concurrent.TimeUnit.SECONDS);if(broker.isAlive())broker.destroyForcibly();MountainPlanet.seed=0;}
    }
    static void approveNext(Path hostDir,String game,PlanetHost host,PeerSession guest)throws Exception{
        final String[][] request={null};await(()->{String[] s=poll(hostDir,game);String[] p=PlanetLink.unpack(s[4]);if(p.length==0)return false;request[0]=PlanetLink.unpack(p[0]);return true;},"Pending visit");
        String[] t=host.issue(guest.identity().uuid,guest.identity().name);PlanetLink.call(hostDir,"APPROVE",game,request[0][0],PlanetLink.pack(t));
    }
    static void tick(MountainWorld w,PlanetHost host,int n){for(int i=0;i<n;i++){w.step(0,0,false,0);host.tick(w);}host.publish(w);}
    static PlanetPlayer visitor(String encoded,String uuid)throws Exception{for(String row:PlanetLink.unpack(encoded)){PlanetPlayer p=new PlanetPlayer(row);if(p.id.equals(uuid))return p;}throw new AssertionError("Visitor missing");}
    static String accountOwner(Path path)throws Exception{Properties p=new Properties();try(InputStream in=Files.newInputStream(path)){p.load(in);}return p.getProperty("uuid");}
    static int bridgePort(Path dir)throws Exception{Properties p=new Properties();try(InputStream in=Files.newInputStream(dir.resolve("planet-bridge.properties"))){p.load(in);}return Integer.parseInt(p.getProperty("port"));}
}
