package app.hibiki;
import android.net.Uri;
import java.io.*;
import java.nio.*;
public class SoftProbe {
  public static void main(String[] args) throws Exception {
    for(String path:args){
        final int[] count={0};
        final double[] power={0};
        try(FileOutputStream out=new FileOutputStream(path+".pcm")) {
          AudioDecoder.decodeOnce(null,Uri.fromFile(new File(path)),(buffer,n)->{
               ByteBuffer pcm=ByteBuffer.allocate(n*2).order(ByteOrder.LITTLE_ENDIAN);
               for(int k=0;k<n;k++) {
                    float x=buffer[k]; power[0]+=x*x; pcm.putShort((short)Math.round(x*32767f));
               }
               out.write(pcm.array());
               count[0]+=n;
          }, false);
          System.out.println(path+" samples="+count[0]+" rms="+Math.sqrt(power[0]/count[0]));
        } catch(Throwable t) {
          System.out.println(path+" "+t);
          t.printStackTrace(System.err);
        }
    }
  }
}
