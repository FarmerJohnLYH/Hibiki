package app.hibiki;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Offline replay for the two production ARM libraries. Never print dialogue. */
public final class DeviceMt {
    private static void elapsed(String label,long start){
        System.out.printf(Locale.ROOT,"%s %.6f s%n",label,(System.nanoTime()-start)/1e9);
    }
    public static void main(String[] a)throws Exception{
        if(a.length!=4)throw new IllegalArgumentException("mode model input.rec output");
        boolean serial="old".equals(a[0]);
        if(!serial&&!"new".equals(a[0]))throw new IllegalArgumentException("mode");
        List<Cue> jp=new ArrayList<>(),zh=new ArrayList<>();
        try(DataInputStream in=new DataInputStream(new FileInputStream(a[2]))){
            while(in.available()>0)jp.add(new Cue(in.readLong(),in.readLong(),in.readUTF()));
        }
        if(jp.isEmpty())throw new IOException("empty input");
        Map<String,String> cache=new LinkedHashMap<String,String>(300,.75f,true){
            protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>256;}
        };
        long load=System.nanoTime();
        try(NativeMt t=new NativeMt(a[1],0,4)){
            elapsed("MT_load",load);
            long begin=System.nanoTime();
            for(Cue c:jp){
                String source=Phrases.forTranslation(c.text),result=cache.get(source);
                if(result==null){
                    if(!serial)MtLookahead.prepare(t,jp,zh.size(),false,cache);
                    result=t.translate(source);
                    cache.put(source,result);
                }
                if(result.trim().isEmpty())throw new IOException("blank");
                zh.add(new Cue(c.startMs,c.endMs,result));
            }
            elapsed("MT_inference",begin);
        }
        elapsed("MT_total",load);
        long export=System.nanoTime();
        try(FileOutputStream f=new FileOutputStream(a[3]+".srt")){
            f.write(Subtitles.export(zh).getBytes(StandardCharsets.UTF_8));
        }
        elapsed("SRT",export);
        try(DataOutputStream f=new DataOutputStream(new FileOutputStream(a[3]+".mt"))){
            for(Cue c:zh){f.writeLong(c.startMs);f.writeLong(c.endMs);f.writeUTF(c.text);}
        }
        System.out.println("units "+zh.size());
        try(BufferedReader status=new BufferedReader(new FileReader("/proc/self/status"))){
            for(String line;(line=status.readLine())!=null;)if(line.startsWith("VmHWM:"))System.out.println(line);
        }catch(IOException ignored){}
    }
}
