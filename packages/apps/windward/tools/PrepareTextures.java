import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import java.io.*;

/** Offline conversion only; retain alpha cutouts and bound imported texture memory. */
public final class PrepareTextures {
    public static void main(String[] args)throws Exception {
        for(String path:args){
            if(path.endsWith(".wav")){audio(new File(path));continue;}
            File file=new File(path);BufferedImage source=ImageIO.read(file);
            if(source==null)throw new IllegalArgumentException("Invalid PNG: "+path);
            double scale=Math.min(1,1024.0/Math.max(source.getWidth(),source.getHeight()));
            BufferedImage image=new BufferedImage(Math.max(1,(int)(source.getWidth()*scale)),Math.max(1,(int)(source.getHeight()*scale)),BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=image.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source,0,0,image.getWidth(),image.getHeight(),null);g.dispose();
            if(!ImageIO.write(image,"png",file))throw new IllegalStateException("PNG writer unavailable");
        }
    }
    private static void audio(File file)throws Exception {
        AudioFormat format=new AudioFormat(22050,16,1,true,false);
        byte[] bytes;
        try(AudioInputStream source=AudioSystem.getAudioInputStream(file);
            AudioInputStream pcm=AudioSystem.getAudioInputStream(format,source);
            ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];int n,remaining=22050*2*24;
            while(remaining>0&&(n=pcm.read(block,0,Math.min(block.length,remaining)))!=-1){out.write(block,0,n);remaining-=n;}
            bytes=out.toByteArray();
        }
        try(AudioInputStream pcm=new AudioInputStream(new ByteArrayInputStream(bytes),format,bytes.length/2)){
            AudioSystem.write(pcm,AudioFileFormat.Type.WAVE,file);
        }
    }
}
