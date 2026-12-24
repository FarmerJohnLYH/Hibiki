package app.hibiki;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** Use with either release. Args: weights directory, TSV of clip ID and float32le PCM path, divisor 32 or 128. */
public class Attenuate {
    public static void main(String[] args)throws Exception {
        int divisor=Integer.parseInt(args[2]);
        if(divisor!=32 && divisor!=128)throw new IllegalArgumentException();
        float scale=32768f/divisor;
        try(Asr engine=new Asr(null,args[0])){
            for(String row:Files.readAllLines(Paths.get(args[1]))){
                String[] t=row.split("\t");
                byte[] data=Files.readAllBytes(Paths.get(t[1]));
                float[] audio=new float[data.length/4];
                ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(audio);
                for(int i=0;i<audio.length;i++) audio[i]=Math.round(audio[i]*scale)/32768f;
                List<Cue> cues=engine.recognize(audio,0);
                long last=0;
                StringBuilder transcript=new StringBuilder();
                for(Cue c:cues){
                    if(c.startMs<last || c.startMs>=c.endMs || c.endMs>(audio.length+15L)/16)
                        throw new AssertionError(t[0]);
                    transcript.append(c.text);
                    last=c.endMs;
                }
                System.out.println(t[0]+"\t"+transcript);
            }
        }
    }
}
