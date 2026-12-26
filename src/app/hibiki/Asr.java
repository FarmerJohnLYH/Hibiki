package app.hibiki;

import android.content.Context;
import android.content.res.AssetManager;
import ai.onnxruntime.OrtException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Offline Japanese recognition. All timestamps are on the unpadded 16 kHz PCM clock. */
public final class Asr implements AutoCloseable {
    private static final int RATE = 16000, MIN_CLIP = RATE * 3 / 2;
    private final HaasAsr engine;
    private boolean closed;

    public Asr(Context ctx) throws Exception {
        this(ctx.getAssets(), privateRoot(ctx));
    }

    private static String privateRoot(Context ctx) throws IOException {
        File dir = ctx.getNoBackupFilesDir();
        if (dir == null || !dir.isDirectory())
            throw new IOException("无法使用应用存储空间，请清理存储后重试。");
        return dir.getAbsolutePath();
    }

    // Android needs sibling files for the external ONNX tensors. JVM tests use an existing directory.
    Asr(AssetManager assets, String root) throws Exception {
        HaasAsr.check();
        File dir = assets == null ? HaasFiles.verify(new File(root)) :
                HaasFiles.install(new File(root), name -> assets.open("asr/" + name, AssetManager.ACCESS_STREAMING));
        try {
            engine = new HaasAsr(dir);
        } catch (OrtException ex) {
            throw new IOException("无法加载日语识别模型，请关闭其他应用后重试。", ex);
        }
    }

    @Override public synchronized void close() throws OrtException {
        if (closed) return;
        closed = true;
        engine.close();
    }

    public synchronized List<Cue> recognize(float[] pcm, long offsetMs) throws Exception {
        return recognize(pcm,offsetMs,null);
    }
    synchronized List<Cue> recognize(float[] pcm,long offsetMs,HaasAsr.Progress progress)throws Exception {
        HaasAsr.check();
        if (closed) throw new IllegalStateException("日语识别器已关闭。");
        float gain = inputGain(pcm);
        if (gain == 0) return new ArrayList<>();
        try {
            int left = Math.max(0, (MIN_CLIP - pcm.length) / 2);
            float[] input = pcm;
            if (pcm.length < MIN_CLIP) {
                // Only an isolated short input is padded. Interior replies keep the full context.
                input = new float[MIN_CLIP];
                System.arraycopy(pcm, 0, input, left, pcm.length);
            }
            if (gain > 1) {
                if (input == pcm) input = pcm.clone();
                for (int i = left; i < left + pcm.length; i++) input[i] *= gain;
            }
            HaasAsr.Result result = engine.transcribe(input,progress);
            if (result.text.isEmpty()) return new ArrayList<>();
            if (left != 0) {
                List<HaasAsr.Token> aligned = new ArrayList<>();
                for (HaasAsr.Token t : result.tokens) {
                    int pos = Math.max(0, Math.min(pcm.length - 1, t.sample - left));
                    aligned.add(new HaasAsr.Token(t.id, pos, t.advanceFrames, t.piece));
                }
                result = new HaasAsr.Result(result.text, aligned);
            }
            List<Cue> output = split(result, pcm.length, offsetMs);
            if (pcm.length < MIN_CLIP && output.size() == 1) {
                Cue one = output.get(0);
                if (one.endMs - one.startMs < 250)
                    output.set(0, new Cue(Math.max(offsetMs, one.endMs - 500), one.endMs, one.text));
            }
            return output;
        } catch (OrtException ex) {
            throw new IOException("日语识别失败，请检查可用内存或重试。", ex);
        }
    }

    // Reject digitally silent input and brief low-level, low-contrast background beds.
    private static float inputGain(float[] x) {
        if(x.length<320)return 0;
        float peak=0;
        double energy=0,low=Double.POSITIVE_INFINITY,high=0;
        for(int i=0;i<x.length;i+=320){
            int end=Math.min(i+320,x.length);
            double e=0;
            for(int j=i;j<end;j++){
                float v=x[j];
                e+=v*v;
                peak=Math.max(peak,Math.abs(v));
            }
            energy+=e;
            if(end-i==320){low=Math.min(low,e/320);high=Math.max(high,e/320);}
        }
        if(energy<=1e-10*x.length) return 0;
        if(x.length<5*RATE && energy<1e-5*x.length && high<1e-4 && high<316.23*low) return 0;
        // Preamplify only very soft, dynamic material. Keep the original gate ahead of
        // gain so a steady noise floor cannot become speech through normalization.
        if(peak<0.0625f && high>=316.23*low && high>0)
            return Math.min(32f,0.25f/peak);
        return 1;
    }

    private static final class Token {
        final int pos;
        final String text;
        Token(int p, String w) { pos = p; text = w; }
    }

    private static boolean space(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85;
    }

    // Decode contiguous byte pieces together. Anchor a joined run at its first byte.
    // The complete result decides which spaces survive window joins and punctuation.
    private static List<Cue> split(HaasAsr.Result r, int samples, long offsetMs) throws InterruptedException {
        List<Token> items = new ArrayList<>();
        int cursor = 0;
        String text = r.text;
        for (int i = 0; i < r.tokens.size();) {
            int first = i++;
            HaasAsr.Token t = r.tokens.get(first);
            if (t.id > 0 && t.id < 257) {
                while (i < r.tokens.size() && r.tokens.get(i).id > 0 && r.tokens.get(i).id < 257) i++;
            }
            String word = HaasAsr.text(r.tokens, first, i);
            int lo = cursor;
            for (int k = 0; k < word.length(); k++) {
                char c = word.charAt(k);
                if (space(c)) continue;
                while (cursor < text.length() && space(text.charAt(cursor))) cursor++;
                if (cursor >= text.length() || text.charAt(cursor++) != c)
                    return fallback(r, samples, offsetMs);
            }
            if (lo == cursor) continue;
            int pos = t.sample;
            if (space(text.charAt(lo)) && !items.isEmpty()) {
                Token prev = items.remove(items.size() - 1);
                items.add(new Token(prev.pos, prev.text + text.substring(lo, cursor)));
            } else items.add(new Token(pos, text.substring(lo, cursor)));
        }
        if (cursor != text.length()) return fallback(r, samples, offsetMs);
        return cues(items, offsetMs, (samples + 15L) / 16L);
    }

    // A byte sequence spanning separate decoder windows can have different UTF-8
    // semantics. In that case keep the engine's exact output, aligned by code point.
    private static List<Cue> fallback(HaasAsr.Result r, int samples, long offset) throws InterruptedException {
        List<Token> words = new ArrayList<>();
        for (int p = 0; p < r.text.length();) {
            int start = p;
            p += Character.charCount(r.text.codePointAt(p));
            while (p < r.text.length() && space(r.text.charAt(p))) {
                do p++; while (p < r.text.length() && space(r.text.charAt(p)));
                if (p < r.text.length()) p += Character.charCount(r.text.codePointAt(p));
            }
            int i = (int)(start * (long) r.tokens.size() / r.text.length());
            words.add(new Token(r.tokens.get(i).sample, r.text.substring(start, p)));
        }
        return cues(words, offset, (samples + 15L) / 16L);
    }
    private static final String[] ENDS = {"です","ます","でした","ました","ません","ください","ましょう","でしょう",
            "だろう","だよ","だね","なのだ","ですか","ますか","だった","ですね","ますね","ですよ","ますよ","ている","ていた"};
    private static final String[] CLAUSES = {"から","ので","けど","なら","して","など","という","すると","するとき","ましたが","ませんが",
            "けれども","または","について","であり","ですが","ながら","として","ために","には","たら","でも","では","だが"};
    private static final String[] UNFINISHED = {"まし","でし","でしょ","ませ","てい","くださ","につ","というこ","ということに","によっ","だっ","だろ","かもしれ","と言っ","ましょ"};
    private static boolean ends(String s, String[] tails) {
        for (String tail : tails) if (s.endsWith(tail)) return true;
        return false;
    }

    private static boolean katakana(char c) { return c >= 'ァ' && c <= 'ヿ'; }
    private static boolean kanji(char c) { return c >= '一' && c <= '鿿'; }

    // Score each cut once. A dynamic program balances reading time, semantic boundaries and pauses.
    private static double boundary(String text, int k, double gap) {
        String left = text.substring(Math.max(0, k - 8), k);
        char p = text.charAt(k - 1), q = text.charAt(k);
        double score = -Math.min(3.5, Math.max(0, gap - .22) * 3.2);
        // Haas emits native punctuation. Never strand it at the start of a new cue.
        if ("。、！？!?，,；;：:…」』）".indexOf(q) >= 0) return 32;
        if ("。！？!?".indexOf(p) >= 0) score -= 7.0;
        else if ("、，,；;：:".indexOf(p) >= 0) score -= 2.9;
        else if (ends(left, ENDS)) score -= 5.3;
        else if (ends(left, CLAUSES)) score -= 2.6;
        else if ("はがをとでにも".indexOf(p) >= 0) score -= 1;
        if (ends(left, UNFINISHED)) score += 12;
        if (text.startsWith("ない", k) || text.startsWith("なかった", k) ||
                text.startsWith("けど", k) || text.startsWith("から", k) ||
                text.startsWith("ので", k) || text.startsWith("ません", k)) score += 5;
        if (left.endsWith("に") && (text.startsWith("よって", k) || text.startsWith("より", k))) score += 6;
        if (left.endsWith("で") && (q == 'す' || text.startsWith("ある", k))) score += 8;
        if ("ゃゅょっぁぃぅぇぉャュョッァィゥェォー".indexOf(q) >= 0) score += 9;
        if ("をはがにのでも".indexOf(q) >= 0 && gap < .7) score += 2;
        if (katakana(p) && katakana(q) || kanji(p) && kanji(q) ||
                (p < 128 && q < 128) || p == 'っ' || p == 'ッ') score += 3.5;
        if (text.startsWith("でしょう", k) || text.startsWith("です", k) ||
                text.startsWith("ます", k) || text.startsWith("ました", k)) score += 4;
        return score;
    }

    private static List<Cue> cues(List<Token> words, long offset, long duration) throws InterruptedException {
        int n = words.size();
        List<Cue> out = new ArrayList<>();
        if (n == 0) return out;
        int[] positions = new int[n + 1], next = new int[n];
        double[] cost = new double[n + 1], cuts = new double[n + 1], gaps = new double[n + 1];
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < n; i++) {
            line.append(words.get(i).text);
            positions[i + 1] = line.length();
        }
        String text = line.toString();
        for (int i = 1; i < n; i++) {
            gaps[i] = (words.get(i).pos - words.get(i - 1).pos) / (double) RATE;
            cuts[i] = boundary(text, positions[i], gaps[i]);
        }
        for (int i = n - 1; i >= 0; i--) {
            if ((i & 63) == 0) HaasAsr.check();
            cost[i] = Double.POSITIVE_INFINITY;
            for (int j = i + 1; j <= Math.min(n, i + 38); j++) {
                double d = (words.get(j - 1).pos - words.get(i).pos) / (double) RATE;
                int len = positions[j] - positions[i];
                double c = cost[j] + cuts[j] + 3.7 + sq((len - 22) / 11.) + sq(Math.max(0, d - 6.5));
                if (len < 6 && gaps[i] < 1 && gaps[j] < 1) c += (6 - len) * 1.3;
                if (j < n && gaps[j] == 0) c += 8;
                if (c < cost[i]) { cost[i] = c; next[i] = j; }
                if (gaps[j] > 2.4 && (gaps[j] > 4.5 || cuts[j] < 0)) break;
            }
        }
        long last = 0;
        for (int i = 0; i < n; i = next[i]) {
            int j = next[i];
            long a = Math.max(last, words.get(i).pos / 16L - 80);
            long b = Math.min(duration, Math.max(a + 650, words.get(j - 1).pos / 16L + 390));
            if (j < n) b = Math.min(b, words.get(j).pos / 16L);
            String caption = text.substring(positions[i], positions[j]);
            if (b <= a && !out.isEmpty()) {
                Cue prev = out.remove(out.size() - 1);
                out.add(new Cue(prev.startMs, prev.endMs, prev.text + caption));
            } else {
                b = Math.min(duration, Math.max(b, a + 1));
                out.add(new Cue(offset + a, offset + b, caption));
                last = b;
            }
        }
        return out;
    }
    private static double sq(double x) { return x * x; }
}
