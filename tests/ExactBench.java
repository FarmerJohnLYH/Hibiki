package app.hibiki;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class ExactBench {
    static long now(){return System.nanoTime();}
    static void save(String file,List<Cue> list)throws Exception{
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(file))){
            for(Cue c:list){out.writeLong(c.startMs);out.writeLong(c.endMs);out.writeUTF(c.text);}
        }
    }
    public static void main(String[] args)throws Exception{
        String prefix=args[0];
        for(String lang:new String[]{"ja","en"}){
            boolean en=lang.equals("en");
            byte[] raw=Files.readAllBytes(Paths.get(args[en?2:1]));
            float[] pcm=new float[raw.length/4];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(pcm);
            String name=prefix+lang;
            File root=new File(args[3]);
            long start=now();
            if(!en)new Thread(()->HaasFiles.preverifyTranslation(root)).start();
            List<Cue> cues;
            if(en)try(EnglishAsr engine=new EnglishAsr(new File("assets/english"))){cues=engine.recognize(pcm,0);}
            else try(Asr engine=new Asr(null,"assets/asr")){cues=Phrases.join(engine.recognize(pcm,0));}
            long asr=now();
            if(cues.isEmpty())throw new AssertionError(lang);
            List<Cue> zh=new ArrayList<>();
            HaasFiles.pack(2).ingest(root,null);
            try(NativeMt mt=new NativeMt(new File(root,"hy3-18b/model.gguf").getPath(),0,3)){
                for(Cue c:cues)zh.add(new Cue(c.startMs,c.endMs,en?mt.translateEnglish(c.text):mt.translate(Phrases.forTranslation(c.text))));
            }
            long translated=now();
            byte[] text=Subtitles.export(zh).getBytes(StandardCharsets.UTF_8);
            Files.write(Paths.get(name+".srt"),text);
            long end=now();
            save(name+".rec",cues);save(name+".mt",zh);
            System.out.printf(Locale.ROOT,"%s %.3fs %d cues ASR %.3f MT %.3f total %.3f%n",lang,pcm.length/16000.,cues.size(),(asr-start)/1e9,(translated-asr)/1e9,(end-start)/1e9);
        }
    }
}
