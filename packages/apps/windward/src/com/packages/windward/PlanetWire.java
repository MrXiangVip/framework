package com.packages.windward;

import com.android.net.PlanetLink;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Ticket proof handshake and direction/counter-bound AES-GCM frames. The bearer secret is never sent. */
final class PlanetWire {
    static byte[] mac(String secret,String text)throws GeneralSecurityException{
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(secret),"HmacSHA256"));return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
    }
    static String proof(String secret,String text)throws GeneralSecurityException{return Base64.getEncoder().encodeToString(mac(secret,text));}
    static boolean proofMatches(String secret,String text,String proof)throws GeneralSecurityException{return MessageDigest.isEqual(proof(secret,text).getBytes(StandardCharsets.UTF_8),proof.getBytes(StandardCharsets.UTF_8));}
    static final class Channel implements AutoCloseable {
        final Socket socket;private final DataInputStream in;private final DataOutputStream out;private final byte[] key;private final int sendDirection,readDirection;private long sent,received;
        Channel(Socket s,String secret,String transcript,boolean server)throws Exception{
            socket=s;in=new DataInputStream(s.getInputStream());out=new DataOutputStream(s.getOutputStream());key=Arrays.copyOf(mac(secret,"key:"+transcript),16);sendDirection=server?1:2;readDirection=server?2:1;
        }
        private byte[] crypt(int mode,byte[] data,int direction,long sequence)throws Exception{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");byte[] nonce=ByteBuffer.allocate(12).putInt(direction).putLong(sequence).array();cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(PlanetLink.VERSION.getBytes(StandardCharsets.UTF_8));return cipher.doFinal(data);
        }
        void send(String... fields)throws Exception{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();PlanetLink.write(new DataOutputStream(bytes),fields);byte[] encoded=crypt(Cipher.ENCRYPT_MODE,bytes.toByteArray(),sendDirection,sent++);
            out.writeInt(encoded.length);out.write(encoded);out.flush();
        }
        String[] read()throws Exception{
            int size=in.readInt();if(size<16||size>65580)throw new IOException("游戏消息长度无效");byte[] data=new byte[size];in.readFully(data);byte[] decoded=crypt(Cipher.DECRYPT_MODE,data,readDirection,received++);return PlanetLink.read(new DataInputStream(new ByteArrayInputStream(decoded)));
        }
        public void close(){try{socket.close();}catch(IOException ignored){}}
    }
    static Channel connect(Socket socket,String[] ticket)throws Exception{
        String clientNonce=PlanetLink.secret();DataOutputStream out=new DataOutputStream(socket.getOutputStream());DataInputStream in=new DataInputStream(socket.getInputStream());
        PlanetLink.write(out,"HELLO",PlanetLink.VERSION,ticket[5],ticket[9],clientNonce,OceanBiome.REVISION);
        String[] reply=PlanetLink.read(in);if(reply.length!=4||!reply[0].equals("CHALLENGE")||!reply[3].equals(OceanBiome.REVISION))throw new IOException("星球拒绝连接，请确认双方已更新至相同的海洋版本");
        String transcript=PlanetLink.pack(ticket[5],ticket[8],ticket[9],clientNonce,reply[1],OceanBiome.REVISION);
        if(!proofMatches(ticket[6],"server:"+transcript,reply[2]))throw new IOException("星球身份校验失败");
        PlanetLink.write(out,"PROOF",proof(ticket[6],"client:"+transcript));return new Channel(socket,ticket[6],transcript,false);
    }
    static Channel accept(Socket socket,String[] hello,String[] ticket)throws Exception{
        if(hello.length!=6||!hello[0].equals("HELLO")||!hello[1].equals(PlanetLink.VERSION)||!hello[5].equals(OceanBiome.REVISION)||!hello[2].equals(ticket[5])||!hello[3].equals(ticket[9])||hello[4].length()!=43||Long.parseLong(ticket[7])<System.currentTimeMillis())throw new IOException("访问凭证无效或已过期");
        String nonce=PlanetLink.secret(),transcript=PlanetLink.pack(ticket[5],ticket[8],ticket[9],hello[4],nonce,OceanBiome.REVISION);
        DataOutputStream out=new DataOutputStream(socket.getOutputStream());PlanetLink.write(out,"CHALLENGE",nonce,proof(ticket[6],"server:"+transcript),OceanBiome.REVISION);String[] proof=PlanetLink.read(new DataInputStream(socket.getInputStream()));
        if(proof.length!=2||!proof[0].equals("PROOF")||!proofMatches(ticket[6],"client:"+transcript,proof[1]))throw new IOException("访客身份校验失败");
        return new Channel(socket,ticket[6],transcript,true);
    }
    static double number(String value)throws IOException{try{double d=Double.parseDouble(value);if(!Double.isFinite(d))throw new NumberFormatException();return d;}catch(NumberFormatException e){throw new IOException("无效数值");}}
}
