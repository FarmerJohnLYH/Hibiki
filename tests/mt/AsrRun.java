package app.hibiki;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
public class AsrRun {
 public static void main(String[] args)throws Exception {
  try(Asr asr=new Asr(null,args[0]+"/assets/asr/")){
   for(String l: Files.readAllLines(Paths.get("refs.tsv"))){
    String sid=l.split("\t")[0];
    byte[] raw=Files.readAllBytes(Paths.get(sid+".raw"));
    float[] x=new float[raw.length/4];
    ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(x);
    long t=System.nanoTime();
    List<Cue> cues=asr.recognize(x,0);
    System.err.printf("%s\t%d\t%d%n",sid,cues.size(),(System.nanoTime()-t)/1000000L);
    for(Cue c:cues)System.out.println(sid+"\t"+c.startMs+"\t"+c.endMs+"\t"+c.text);
   }
  }
 }
}
