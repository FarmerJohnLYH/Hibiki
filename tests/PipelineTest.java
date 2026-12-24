package app.hibiki;
import java.util.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.channels.*;
/** Linux test. Decode container externally, feed same PCM sink, ASR, MT and SRT classes. */
public final class PipelineTest {
    public static void main(String[] args)throws Exception{
        Map<String,List<Cue>> jp=new LinkedHashMap<>();
        try(Asr asr=new Asr(null,"assets/asr/")){
            for(String spec:args){
                String[] parts=spec.split(":");
                byte[] bytes=Files.readAllBytes(Paths.get(parts[0]));
                int rate=Integer.parseInt(parts[1]),ch=Integer.parseInt(parts[2]);
                long start=System.nanoTime();
                FloatBuffer audio=FloatBuffer.allocate(16000*60);
                AudioDecoder.Timeline timeline=new AudioDecoder.Timeline((x,n)->audio.put(x,0,n));
                timeline.configure(rate,ch,2,0);
                int step=1024*ch*2;
                for(int pos=0;pos<bytes.length;pos+=step)
                    timeline.accept(ByteBuffer.wrap(bytes,pos,Math.min(step,bytes.length-pos)),Math.round(pos*500000.0/rate/ch));
                timeline.finish();
                List<Cue> rec=Phrases.join(asr.recognize(Arrays.copyOf(audio.array(),audio.position()),0));
                if(rec.isEmpty())throw new AssertionError(spec);
                long t=(System.nanoTime()-start)/1000000;
                System.out.println(spec+"\t"+audio.position()+"\t"+t+"ms\t"+rec.get(0).text);
                jp.put(parts[0],rec);
            }
        }
        try(NativeMt t=new NativeMt("assets/mt/ja-zh.gguf",0,2)){
            for(String file:jp.keySet()){
                List<Cue> zh=new ArrayList<>();
                for(Cue x:jp.get(file))zh.add(new Cue(x.startMs,x.endMs,t.translate(Phrases.forTranslation(x.text))));
                String srt=Subtitles.srt(zh);
                if(!srt.contains(" --> ")||!srt.endsWith("\r\n\r\n"))throw new AssertionError(file);
                System.out.println(file+"\t"+srt.replace("\r\n"," "));
                Files.write(Paths.get(file+".srt"),srt.getBytes("UTF-8"));
            }
        }
    }
}
