package app.hibiki;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Desktop benchmark. Decode a video, then mirror Job's Japanese chunking, cache and export. */
public class VideoBench {
    static long now(){return System.nanoTime();}
    static void time(String name,long start){
        System.out.printf(Locale.ROOT,"%s %.6f s%n",name,(now()-start)/1e9);
    }
    static float[] decode(String video)throws Exception{
        Process p=new ProcessBuilder("ffmpeg","-nostdin","-loglevel","error","-i",video,"-map","0:a:0",
            "-ac","1","-ar","16000","-f","f32le","-").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        byte[] bytes;
        try(InputStream in=p.getInputStream()){bytes=in.readAllBytes();}
        if(p.waitFor()!=0||bytes.length==0)throw new IOException("decode failed");
        float[] data=new float[bytes.length/4];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(data);
        return data;
    }
    static List<Cue> recognize(float[] data)throws Exception{
        List<Cue> all=new ArrayList<>();
        try(Asr engine=new Asr(null,"assets/asr")){
            for(int a=0;a<data.length;){
                int end=Math.min(a+120*16000,data.length);
                if(end-a==120*16000){
                    int limit=end;
                    double lowest=Double.MAX_VALUE;
                    for(int start=limit-64000;start+1600<=limit;start+=1600){
                        double power=0;
                        for(int j=start;j<start+1600;j++)power+=data[j]*data[j];
                        if(power<lowest){lowest=power;end=start+800;}
                    }
                }
                all.addAll(engine.recognize(Arrays.copyOfRange(data,a,end),a/16));
                a=end;
                System.out.println("samples "+a+" cues "+all.size());
            }
        }
        return Phrases.join(all);
    }
    static void translate(List<Cue> jp,File model,int threads,String out)throws Exception{
        long load=now();
        List<Cue> zh=new ArrayList<>();
        Map<String,String> cache=new LinkedHashMap<>(300,.75f,true){
            protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>256;}
        };
        try(NativeMt t=new NativeMt(model.getPath(),0,threads)){
            time("MT_load",load);
            long translation=now();
            for(Cue c:jp){
                String source=Phrases.forTranslation(c.text);
                String text=cache.get(source);
                if(text==null){
                    if(!Boolean.getBoolean("hibiki.serial"))MtLookahead.prepare(t,jp,zh.size(),false,cache);
                    text=t.translate(source);cache.put(source,text);
                }
                if(text.isBlank())throw new IOException("blank");
                zh.add(new Cue(c.startMs,c.endMs,text));
                if(zh.size()%10==0)time("translated_"+zh.size(),translation);
            }
            time("MT_inference",translation);
        }
        time("MT_total",load);
        long export=now();
        String srt=Subtitles.export(zh);
        Files.writeString(Paths.get(out+".srt"),srt);
        time("SRT",export);
        System.out.println("units "+jp.size()+" unique "+cache.size()+" blocks "+srt.split("\r\n\r\n").length);
        ExactBench.save(out+".mt",zh);
    }
    public static void main(String[] args)throws Exception{
        File root=new File(args[1]);
        File model=new File(root,"hy3-18b/model.gguf");
        int threads=Integer.parseInt(args[2]);
        long start=now();
        List<Cue> jp;
        if(args[0].endsWith(".rec")){
            jp=new ArrayList<>();
            try(DataInputStream in=new DataInputStream(new FileInputStream(args[0]))){
                while(in.available()>0)jp.add(new Cue(in.readLong(),in.readLong(),in.readUTF()));
            }
        }else{
            new Thread(()->HaasFiles.preverifyTranslation(root)).start();
            float[] data=decode(args[0]);
            time("decode",start);
            long asr=now();
            jp=recognize(data);
            time("ASR",asr);
            ExactBench.save(args[3]+".rec",jp);
            HaasFiles.pack(2).ingest(root,null);
        }
        if(jp.isEmpty())throw new AssertionError();
        translate(jp,model,threads,args[3]);
        time("total",start);
    }
}
