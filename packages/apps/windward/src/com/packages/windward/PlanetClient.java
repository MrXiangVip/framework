package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.*;
import java.net.*;
import java.util.*;

/** One bounded TCP channel to a friend's authority; no game-state mutation on the network thread. */
final class PlanetClient implements AutoCloseable {
    final String[] ticket;volatile String[] snapshot;volatile String failure="";volatile boolean connected,closed;private volatile String[] input={"INPUT","0","0","0","0","1","0"};private volatile Socket socket;private Thread thread;
    PlanetClient(String[] ticket){this.ticket=ticket.clone();}
    void start(){thread=new Thread(this::run,"windward-planet-client");thread.setDaemon(true);thread.start();}
    private void run(){try{
        if(ticket.length!=10||!ticket[2].equals(PlanetLink.VERSION)||Long.parseLong(ticket[7])<System.currentTimeMillis())throw new IOException("访问凭证已失效或版本不一致");
        String[] addresses=ticket[3].split(",");if(addresses.length>8)throw new IOException("连接地址过多");int port=Integer.parseInt(ticket[4]);PlanetWire.Channel channel=null;
        for(String address:addresses){if(closed)return;try{PlanetHost.validateAddress(address);Socket s=new Socket();socket=s;s.connect(new InetSocketAddress(address,port),650);s.setSoTimeout(3000);s.setTcpNoDelay(true);channel=PlanetWire.connect(s,ticket);break;}catch(Exception e){if(socket!=null)try{socket.close();}catch(IOException ignored){}}}
        if(channel==null)throw new IOException("无法连接好友，请确认双方处于同一局域网或虚拟局域网，并允许星球端口通信");
        try(PlanetWire.Channel active=channel){connected=true;while(!closed){long begin=System.nanoTime();active.send(input);String[] packet=active.read();if(packet.length==6&&packet[0].equals("SNAP")&&packet[1].equals(PlanetLink.VERSION)&&packet[2].equals(ticket[0])&&packet[3].equals(ticket[1]))snapshot=packet;else if(packet.length!=1||!packet[0].equals("WAIT"))throw new IOException("好友星球数据不匹配");long ms=50-(System.nanoTime()-begin)/1000000;if(ms>0)Thread.sleep(ms);}}
    }catch(Exception e){if(!closed)failure=e.getMessage()==null?"好友星球连接中断":e.getMessage();}finally{connected=false;if(socket!=null)try{socket.close();}catch(IOException ignored){}}}
    void input(int keys,double yaw,long jump,long interact,boolean paused){input=new String[]{"INPUT",Integer.toString(keys),Double.toString(yaw),Long.toString(jump),Long.toString(interact),paused?"1":"0","0"};}
    public void close(){closed=true;connected=false;if(socket!=null)try{socket.close();}catch(IOException ignored){}if(thread!=null)thread.interrupt();}
}
