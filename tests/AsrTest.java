package app.hibiki;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * Run with Android API 35 stubs and the ONNX Runtime host JAR with its native library
 * on java.library.path / LD_LIBRARY_PATH. Arguments are optional Japanese .f32le
 * mono 16kHz input files. Writes [start ms, end ms, text] TSV rows to stdout.
 */
public final class AsrTest {
    private static final int SECOND = 16000;
    public static void main(String[] args) throws Exception {
        try (Asr engine = new Asr(null, "assets/asr/")) {
            for (String file : args) {
                byte[] raw = Files.readAllBytes(new File(file).toPath());
                float[] input = new float[raw.length / 4];
                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(input);
                long offset = 12345, previous = offset;
                boolean any = false;
                for (int start = 0, end; start < input.length; start = end) {
                    int limit = Math.min(start + 120 * SECOND, input.length);
                    end = limit;
                    if (limit - start == 120 * SECOND) {
                        double min = Double.POSITIVE_INFINITY;
                        for (int p = limit - 4 * SECOND; p < limit; p += 1600) {
                            double power = 0;
                            for (int i = p; i < p + 1600; i++) power += input[i] * input[i];
                            if (power < min) { min = power; end = p + 800; }
                        }
                    }
                    List<Cue> cues = engine.recognize(Arrays.copyOfRange(input, start, end), offset + start/16);
                    for (Cue c : cues) {
                        if (c.startMs < previous || c.endMs <= c.startMs || c.endMs > offset + (end+15)/16 || c.text.trim().isEmpty())
                            throw new AssertionError("Invalid subtitle at " + c.startMs);
                        System.out.println((c.startMs-offset) + "\t" + (c.endMs-offset) + "\t" + c.text);
                        previous = c.endMs;
                        any = true;
                    }
                }
                if (!any) throw new AssertionError("No recognized speech in " + file);
            }
            if (!engine.recognize(new float[15*SECOND], 0).isEmpty()) throw new AssertionError("Silence");
            Thread.currentThread().interrupt();
            try {
                engine.recognize(new float[SECOND], 0);
                throw new AssertionError("Cancellation ignored");
            } catch (InterruptedException expected) {
                Thread.interrupted();
            }
        }
    }
}
