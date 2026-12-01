package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Host authority. Socket threads exchange immutable inputs/snapshots; only tick mutates worlds. */
final class PlanetHost implements AutoCloseable {
    private static final class Slot {final String[] ticket;final String name;Slot(String[] t,String n){ticket=t;name=n;}}
    private static final class Peer {final String id,name;final PlanetWire.Channel channel;volatile String[] input,snapshot;volatile long lastInput=System.nanoTime();MountainWorld world;long jump,interact;Peer(String id,String name,PlanetWire.Channel channel){this.id=id;this.name=name;this.channel=channel;}}
    private final Map<String,Slot> tickets=new ConcurrentHashMap<>();private final Map<String,Peer> peers=new ConcurrentHashMap<>();
    private final Set<Socket> sockets=Collections.newSetFromMap(new ConcurrentHashMap<Socket,Boolean>());
    private final ServerSocket server;private final ThreadPoolExecutor clients=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(4),r->{Thread t=new Thread(r,"windward-guest-socket");t.setDaemon(true);return t;});
    final String owner,name,planet,addresses;final long seed;volatile boolean closed;private volatile String[] snapshot={"WAIT"};private int frames;
    PlanetHost(String owner,String name,PlanetSave save)throws IOException{
        this.owner=owner;this.name=name;planet=save.id;seed=save.seed;server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(System.getProperty("framework.windward.bind","0.0.0.0"),Integer.getInteger("framework.windward.port",0)),8);addresses=addresses();
        Thread accept=new Thread(()->{while(!closed)try{Socket s=server.accept();s.setSoTimeout(5000);s.setTcpNoDelay(true);sockets.add(s);try{clients.execute(()->serve(s));}catch(RejectedExecutionException e){sockets.remove(s);s.close();}}catch(IOException ignored){}},"windward-planet-accept");accept.setDaemon(true);accept.start();
    }
    int port(){return server.getLocalPort();}
    static String addresses()throws IOException{
        String configured=System.getProperty("framework.windward.advertiseHost","").trim();if(!configured.isEmpty()){validateAddress(configured);return configured;}
        LinkedHashSet<String> result=new LinkedHashSet<>();Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
        while(all!=null&&all.hasMoreElements()){NetworkInterface ni=all.nextElement();if(!ni.isUp()||ni.isLoopback())continue;Enumeration<InetAddress> values=ni.getInetAddresses();while(values.hasMoreElements()){InetAddress a=values.nextElement();if(a instanceof Inet4Address&&a.isSiteLocalAddress()&&result.size()<7)result.add(a.getHostAddress());}}
        result.add("127.0.0.1");return String.join(",",result);
    }
    static void validateAddress(String value)throws IOException{
        if(!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IOException("请使用局域网或虚拟局域网 IPv4 地址");InetAddress a=InetAddress.getByName(value);byte[] b=a.getAddress();boolean vpn=(b[0]&255)==100&&(b[1]&255)>=64&&(b[1]&255)<=127;
        if(!(a.isSiteLocalAddress()||a.isLoopbackAddress()||a.isLinkLocalAddress()||vpn))throw new IOException("第一版仅支持局域网或虚拟局域网地址");
    }
    String[] issue(String visitor,String visitorName){
        if(peers.size()>=4)throw new IllegalStateException("星球已达到 4 位访客上限");long now=System.currentTimeMillis();tickets.values().removeIf(s->Long.parseLong(s.ticket[7])<now);
        if(tickets.size()>=8)throw new IllegalStateException("请等待已有访问凭证使用或过期");
        String[] ticket={planet,Long.toString(seed),PlanetLink.VERSION,addresses,Integer.toString(port()),UUID.randomUUID().toString(),PlanetLink.secret(),Long.toString(now+60000),owner,visitor};tickets.put(ticket[5],new Slot(ticket,visitorName));return ticket;
    }
    void revoke(String id){tickets.remove(id);}
    void retainFriends(Set<String> friends){for(Slot s:tickets.values())if(!friends.contains(s.ticket[9]))tickets.remove(s.ticket[5]);for(Peer p:peers.values())if(!friends.contains(p.id)){peers.remove(p.id,p);p.channel.close();}}
    int guests(){return peers.size();}
    private void serve(Socket socket){Peer peer=null;try{
        String[] hello=PlanetLink.read(new DataInputStream(socket.getInputStream()));if(hello.length!=6)throw new IOException("无效连接");Slot slot=tickets.get(hello[2]);if(slot==null)throw new IOException("凭证已失效");
        PlanetWire.Channel channel=PlanetWire.accept(socket,hello,slot.ticket);
        synchronized(tickets){if(!tickets.remove(hello[2],slot)||peers.size()>=4||peers.containsKey(slot.ticket[9]))throw new IOException("凭证已使用或访客已连接");peer=new Peer(slot.ticket[9],slot.name,channel);peers.put(peer.id,peer);}
        while(!closed){String[] input=channel.read();validateInput(input);peer.input=input;peer.lastInput=System.nanoTime();channel.send(peer.snapshot==null?new String[]{"WAIT"}:peer.snapshot);}
    }catch(Exception ignored){}finally{if(peer!=null)peers.remove(peer.id,peer);sockets.remove(socket);try{socket.close();}catch(IOException ignored){}}}
    static void validateInput(String[] p)throws IOException{
        if(p.length!=7||!p[0].equals("INPUT"))throw new IOException("无效操作");try{int keys=Integer.parseInt(p[1]);if(keys<0||keys>31)throw new NumberFormatException();PlanetWire.number(p[2]);long j=Long.parseLong(p[3]),e=Long.parseLong(p[4]);if(j<0||j>Integer.MAX_VALUE||e<0||e>Integer.MAX_VALUE||!(p[5].equals("0")||p[5].equals("1"))||p[6].length()>32)throw new NumberFormatException();}catch(NumberFormatException e){throw new IOException("操作无效");}
    }
    void tick(MountainWorld host){
        for(Peer p:peers.values()){
            if(p.world==null){p.world=new MountainWorld();p.world.visitor=true;for(int i=0;i<12;i++){double a=i*Math.PI/6;MountainPlanet.Move m=MountainPlanet.advance(host.x,host.z,Math.sin(a)*2,Math.cos(a)*2);p.world.x=m.x;p.world.z=m.z;p.world.y=p.world.floor();if(!p.world.blocked(m.x,m.z))break;}}
            MountainWorld w=p.world;w.time=host.time-MountainWorld.STEP;w.puzzle.stoneZ=host.puzzle.stoneZ;w.puzzle.powered=host.puzzle.powered;
            String[] in=p.input;int keys=0;double yaw=0;
            if(in!=null&&System.nanoTime()-p.lastInput<500000000L&&in[5].equals("0"))try{
                keys=Integer.parseInt(in[1]);yaw=PlanetWire.number(in[2]);long jump=Long.parseLong(in[3]),interact=Long.parseLong(in[4]);if(jump>p.jump){w.jump();p.jump=jump;}if(interact>p.interact){w.interact();p.interact=interact;}
            }catch(IOException ignored){}
            w.step(((keys&8)!=0?1:0)-((keys&4)!=0?1:0),((keys&1)!=0?1:0)-((keys&2)!=0?1:0),(keys&16)!=0,yaw);
        }
        if(++frames%6==0)publish(host);
    }
    void publish(MountainWorld host){
        List<String> players=new ArrayList<>();players.add(PlanetPlayer.capture(owner,name,host));for(Peer p:peers.values())if(p.world!=null)players.add(PlanetPlayer.capture(p.id,p.name,p.world));
        snapshot=new String[]{"SNAP",PlanetLink.VERSION,planet,Long.toString(seed),PlanetLink.pack(players.toArray(new String[0])),PlanetLink.pack(Double.toString(host.time),Double.toString(host.puzzle.stoneZ),Boolean.toString(host.puzzle.powered),Boolean.toString(host.journey.complete),Integer.toString(host.combat.enemyHealth),Double.toString(host.combat.x),Double.toString(host.combat.z),Double.toString(host.combat.facing),host.combat.state.name(),Boolean.toString(host.paused))};
        for(Peer p:peers.values())if(p.world!=null)p.snapshot=snapshot;
    }
    List<String> poses(){List<String> result=new ArrayList<>();for(Peer p:peers.values())if(p.world!=null)result.add(PlanetPlayer.capture(p.id,p.name,p.world));return result;}
    public void close(){if(closed)return;closed=true;tickets.clear();try{server.close();}catch(IOException ignored){}for(Socket s:sockets)try{s.close();}catch(IOException ignored){}sockets.clear();peers.clear();clients.shutdownNow();}
}
