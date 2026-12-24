package app.hibiki;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;
/** Input columns clip-id, waveform-path, reference (unused). Writes private subtitle files. */
public final class EnglishSpeechBench {
    public static void main(String[] args) throws Exception {
        Path folder=Paths.get(args[3]);
        Map<String,List<Cue>> byClip=new LinkedHashMap<>();
        try (EnglishAsr asr = new EnglishAsr(new File(args[0]))) {
            for (String row : Files.readAllLines(Paths.get(args[1]))) {
                String[] r=row.split("\t",3);
                byte[] raw=Files.readAllBytes(Paths.get(r[1]));
                float[] audio=new float[raw.length / 4];
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(audio);
                byClip.put(r[0],asr.recognize(audio,0));
            }
        }
        Map<String,String> cache=new HashMap<>();
        try (NativeMt mt=new NativeMt(args[2],0,2)) {
            for (Map.Entry<String,List<Cue>> clip : byClip.entrySet()) {
                String id=clip.getKey();
                List<Cue> zh=new ArrayList<>();
                for(Cue c:clip.getValue()) {
                    String text=cache.get(c.text);
                    if(text==null){text=mt.translateEnglish(c.text); cache.put(c.text,text);}
                    System.out.println(id+"\t"+c.startMs+"\t"+c.endMs+"\t"+c.text+"\t"+text);
                    zh.add(new Cue(c.startMs,c.endMs,text));
                }
                cache.clear();
                String srt=Subtitles.srt(zh);
                Files.write(folder.resolve(id+".srt"),srt.getBytes("UTF-8"));
            }
        }
    }
}
