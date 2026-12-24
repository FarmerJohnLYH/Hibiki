package app.hibiki;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
public class AacLcTest {
    public static void main(String[] args) throws Exception {
        if(AacLc.supports(new byte[]{0,0}) || AacLc.supports(new byte[]{0x11,(byte)0xb0}))
            throw new AssertionError("invalid config accepted");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(args[0])));
                OutputStream out=new BufferedOutputStream(new FileOutputStream(args[1]))){
            byte[] asc=new byte[in.readInt()];in.readFully(asc);
            AacLc d=new AacLc(asc);
            AudioDecoder.Timeline tl=new AudioDecoder.Timeline((x,n)->{
                ByteBuffer pcm=ByteBuffer.allocate(4*n).order(ByteOrder.LITTLE_ENDIAN);
                pcm.asFloatBuffer().put(x,0,n);out.write(pcm.array());
            });
            for(int n=in.readInt();n>0;n--){
                long pts=in.readLong();
                byte[] frame=new byte[in.readInt()];in.readFully(frame);d.feed(frame,pts,tl);
            }
            tl.finish();
        }
    }
}
