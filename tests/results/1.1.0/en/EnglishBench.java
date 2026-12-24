package app.hibiki;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
/** English ASR host benchmark. Private output columns: clip ID and transcript. */
public final class EnglishBench {
    public static void main(String[] args) throws Exception {
        long start = System.nanoTime();
        long duration = 0, elapsed = 0;
        long offset = 3840037;
        int clips = 0, cues = 0, blank = 0;
        try (EnglishAsr asr = new EnglishAsr(new File(args[0]))) {
            System.err.println("load_ms\t" + (System.nanoTime() - start) / 1000000);
            for (String line : Files.readAllLines(Paths.get(args[1]))) {
                String[] r = line.split("\t",3);
                byte[] raw = Files.readAllBytes(Paths.get(r[1]));
                if (raw.length % 4 != 0) throw new AssertionError("invalid PCM");
                float[] audio = new float[raw.length / 4];
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(audio);
                start = System.nanoTime();
                List<Cue> pieces = asr.recognize(audio, offset);
                long delta = System.nanoTime() - start;
                long last = offset;
                StringBuilder text = new StringBuilder();
                for (Cue c : pieces) {
                    if (c.startMs < last || c.endMs <= c.startMs || c.endMs > offset + (audio.length + 15L) / 16 || c.text.trim().isEmpty()) {
                        throw new AssertionError("bad cue "+r[0]+" "+last+" "+c.startMs+" "+c.endMs+" limit "+(offset+(audio.length+15L)/16));
                    }
                    last = c.endMs;
                    if (text.length() > 0) text.append(' ');
                    text.append(c.text.replaceAll("\\s+"," ").trim());
                }
                duration += audio.length;
                elapsed += delta;
                clips++;
                cues += pieces.size();
                if (pieces.isEmpty()) blank++;
                System.out.println(r[0] + "\t" + text);
                System.err.printf(Locale.ROOT, "%s\t%d\t%d\t%.3f%n",r[0],audio.length,pieces.size(),delta/1e6);
            }
        }
        System.err.printf(Locale.ROOT, "total clips %d cues %d blank %d duration_s %.3f elapsed_s %.3f RTF %.4f%n",clips,cues,blank,duration/16000.,elapsed/1e9,elapsed*16000./1e9/duration);
    }
}
