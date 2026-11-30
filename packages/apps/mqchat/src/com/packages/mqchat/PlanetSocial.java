package com.packages.mqchat;

import com.android.net.PlanetLink;
import com.packages.mqchat.PeerStore.Contact;
import java.io.*;
import java.net.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Encrypted friend-only planet signalling. Direct game traffic never uses the MQTT broker. */
public final class PlanetSocial implements AutoCloseable {
    private final PeerSession session;private final Path directory;private final String secret=PlanetLink.secret();
    private final ServerSocket bridge;private final FileChannel lockFile;private final FileLock lock;
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,4,10,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(16),r->{Thread t=new Thread(r,"mqchat-planet-ipc");t.setDaemon(true);return t;});
    private final Map<String,String[]> pending=new LinkedHashMap<>(),waiting=new HashMap<>(),states=new HashMap<>();
    private final LinkedHashMap<String,Long> seen=new LinkedHashMap<>();
    private String game="",notice="在风起山野按 H 开放星球";private long heartbeat;private String[] host,grant;private volatile boolean closed;
    public PlanetSocial(PeerSession session,Path directory)throws IOException{
        this.session=session;this.directory=directory;Files.createDirectories(directory);
        lockFile=FileChannel.open(directory.resolve("planet-bridge.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        FileLock acquired;try{acquired=lockFile.tryLock();}catch(OverlappingFileLockException e){lockFile.close();throw new IOException("该账号的星球桥接已启动");}
        if(acquired==null){lockFile.close();throw new IOException("该账号的星球桥接已启动");}lock=acquired;
        try{bridge=new ServerSocket(0,16,InetAddress.getLoopbackAddress());Properties p=new Properties();p.setProperty("port",Integer.toString(bridge.getLocalPort()));p.setProperty("secret",secret);PlanetLink.atomicProperties(directory.resolve("planet-bridge.properties"),p);}catch(IOException e){lock.release();lockFile.close();throw e;}
        Thread accept=new Thread(()->{while(!closed)try{Socket socket=bridge.accept();try{workers.execute(()->serve(socket));}catch(RejectedExecutionException e){socket.close();}}catch(IOException e){if(!closed)notice="本机星球连接已停止";}},"mqchat-planet-accept");accept.setDaemon(true);accept.start();
    }
    private void serve(Socket socket){try(Socket s=socket){s.setSoTimeout(2000);DataInputStream in=new DataInputStream(s.getInputStream());DataOutputStream out=new DataOutputStream(s.getOutputStream());
        if(!MessageDigest.isEqual(secret.getBytes("UTF-8"),in.readUTF().getBytes("UTF-8")))return;
        String[] input=PlanetLink.read(in);String[] result;try{synchronized(session){result=command(input);}}catch(Exception e){result=new String[]{"ERROR",e.getMessage()==null?"星球操作失败":e.getMessage()};}PlanetLink.write(out,result);
    }catch(IOException ignored){}}
    private String[] command(String[] c)throws Exception{
        if(c.length<2)throw new IOException("缺少游戏会话");UUID.fromString(c[1]);long now=System.currentTimeMillis();expire(now);
        if(!game.isEmpty()&&!game.equals(c[1])&&now-heartbeat<6000)throw new IOException("另一个风起山野窗口正在使用此账号");
        if(!game.equals(c[1])){stop();game=c[1];}heartbeat=now;
        switch(c[0]){
        case "POLL":
            List<String> requests=new ArrayList<>();for(String[] p:pending.values())requests.add(PlanetLink.pack(p));
            List<String> friends=new ArrayList<>();for(Contact ctc:session.store.contacts())if(ctc.state.equals("accepted"))friends.add(ctc.profile.uuid);
            return new String[]{"OK",session.identity().uuid,session.identity().name,Boolean.toString(session.connected()),Boolean.toString(host!=null),PlanetLink.pack(requests.toArray(new String[0])),grant==null?"":PlanetLink.pack(grant),notice,PlanetLink.pack(friends.toArray(new String[0]))};
        case "OPEN":
            if(!session.connected())throw new IOException("请先连接 MQCHAT");if(c.length!=7||!c[2].equals(PlanetLink.planet(session.identity().uuid))||Long.parseLong(c[3])!=PlanetLink.seed(session.identity().uuid)||!c[6].equals(PlanetLink.VERSION))throw new IOException("星球版本或身份不匹配");
            int port=Integer.parseInt(c[4]);if(port<1||port>65535||c[5].length()>1024)throw new IOException("星球地址无效");
            host=new String[]{c[2],c[3],c[4],c[5],c[6]};notice="星球已开放，等待好友申请";announce();break;
        case "CLOSE":stop();break;
        case "APPROVE":
            if(c.length!=4||host==null||!session.connected())throw new IOException("星球未开放");String[] request=pending.get(c[2]);if(request==null)throw new IOException("访问申请已失效");
            String[] ticket=PlanetLink.unpack(c[3]);if(ticket.length!=10||!ticket[0].equals(host[0])||!ticket[1].equals(host[1])||!ticket[2].equals(host[4])||!ticket[3].equals(host[3])||!ticket[4].equals(host[2])||!ticket[8].equals(session.identity().uuid)||!ticket[9].equals(request[1]))throw new IOException("访问凭证与申请不匹配");
            long expiry=Long.parseLong(ticket[7]);if(expiry<=now||expiry>now+65000)throw new IOException("凭证过期时间无效");
            send(request[1],"GRANT",c[2],c[3]);pending.remove(c[2]);notice="已同意 "+request[2]+" 访问星球";break;
        case "DENY":
            if(c.length!=3)throw new IOException("无效申请");String[] denied=pending.remove(c[2]);if(denied!=null)send(denied[1],"DENY",c[2],"主人暂未同意访问");break;
        case "TAKEN":if(c.length==3&&grant!=null&&grant[5].equals(c[2]))grant=null;break;
        case "DETACH":stop();grant=null;game="";break;
        default:throw new IOException("未知星球操作");
        }
        session.planetChanged();return new String[]{"OK"};
    }
    public void request(String uuid)throws Exception{synchronized(session){
        requireFriend(uuid);if(!session.connected())throw new IOException("请先连接 MQCHAT");expire(System.currentTimeMillis());
        if(waiting.size()>=4)throw new IOException("请等待已有访问申请完成");String id=UUID.randomUUID().toString();waiting.put(id,new String[]{uuid,Long.toString(System.currentTimeMillis()+60000)});send(uuid,"REQUEST",id,PlanetLink.VERSION);notice="访问申请已发送，请打开风起山野等待主人批准";session.planetChanged();
    }}
    private Contact requireFriend(String uuid)throws Exception{Contact c=session.store.contact(uuid);if(c==null||!c.state.equals("accepted"))throw new IOException("只有已添加的好友可以访问星球");return c;}
    private void send(String uuid,String kind,String ref,String body)throws Exception{session.sendPlanet(uuid,PlanetLink.pack(kind,ref,body));}
    void receive(String from,String payload,long timestamp)throws Exception{
        long now=System.currentTimeMillis();if(Math.abs(now-timestamp)>60000)return;requireFriend(from);expire(now);String[] p=PlanetLink.unpack(payload);if(p.length!=3)return;
        if(p[0].equals("STATE")){String[] state=PlanetLink.unpack(p[2]);if(state.length==2)states.put(from,new String[]{state[0],Long.toString(now)});return;}
        if(p[0].equals("REQUEST")){
            UUID.fromString(p[1]);String key=from+":"+p[1];if(seen.containsKey(key))return;seen.put(key,now);while(seen.size()>256)seen.remove(seen.keySet().iterator().next());
            if(host==null||!p[2].equals(PlanetLink.VERSION)){send(from,"DENY",p[1],"好友尚未开放星球，或游戏版本不同");return;}
            if(pending.size()>=8){send(from,"DENY",p[1],"访问申请较多，请稍后再试");return;}
            Contact contact=requireFriend(from);pending.put(p[1],new String[]{p[1],from,contact.profile.name,Long.toString(now+60000)});notice=contact.profile.name+" 申请访问星球";
        }else{
            String[] request=waiting.get(p[1]);if(request==null||!request[0].equals(from))return;
            if(p[0].equals("GRANT")){
                String[] t=PlanetLink.unpack(p[2]);if(t.length!=10||!t[8].equals(from)||!t[9].equals(session.identity().uuid)||!t[0].equals(PlanetLink.planet(from))||Long.parseLong(t[1])!=PlanetLink.seed(from)||!t[2].equals(PlanetLink.VERSION)||Long.parseLong(t[7])<now||Long.parseLong(t[7])>now+65000)return;
                UUID.fromString(t[5]);if(t[6].length()!=43)return;grant=t;notice="好友已同意，请切换到风起山野进入星球";waiting.clear();
            }else if(p[0].equals("DENY")){waiting.remove(p[1]);notice=p[2];}
        }
        session.planetChanged();
    }
    void announce()throws Exception{
        expire(System.currentTimeMillis());if(!session.connected())return;
        for(Contact c:session.store.contacts())if(c.state.equals("accepted"))send(c.profile.uuid,"STATE",UUID.randomUUID().toString(),PlanetLink.pack(host==null?"closed":"open",PlanetLink.VERSION));
    }
    private void expire(long now){
        if(host!=null&&now-heartbeat>6000)stop();
        pending.values().removeIf(p->Long.parseLong(p[3])<now);waiting.values().removeIf(p->Long.parseLong(p[1])<now);
        if(grant!=null&&Long.parseLong(grant[7])<now)grant=null;
    }
    void stop(){boolean open=host!=null;host=null;pending.clear();notice="星球已关闭";if(open&&session.connected())try{announce();}catch(Exception ignored){}}
    void offline(){host=null;pending.clear();waiting.clear();grant=null;states.clear();notice="MQCHAT 离线，星球互访已停止";}
    public String notice(){synchronized(session){return notice;}}
    public String friendState(String uuid){synchronized(session){String[] s=states.get(uuid);return s!=null&&System.currentTimeMillis()-Long.parseLong(s[1])<30000&&s[0].equals("open")?"星球开放中":"星球未开放";}}
    @Override public void close(){closed=true;try{bridge.close();}catch(IOException ignored){}workers.shutdownNow();try{Properties p=new Properties();try(InputStream in=Files.newInputStream(directory.resolve("planet-bridge.properties"))){p.load(in);}if(secret.equals(p.getProperty("secret")))Files.deleteIfExists(directory.resolve("planet-bridge.properties"));}catch(IOException ignored){}try{lock.release();lockFile.close();}catch(IOException ignored){}}
}
