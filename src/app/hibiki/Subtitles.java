package app.hibiki;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** SRT layout in display columns. One Chinese character normally occupies two. */
public final class Subtitles {
    private static final int ROW = 36, MIN_MS = 650;
    private static final String NL = "\r\n";
    private Subtitles() {}

    // Only process serialized cue bodies, after translation and sentence layout.
    private static final java.util.regex.Pattern APOSTROPHE =
            java.util.regex.Pattern.compile("(?<=\\p{L})['’](?=\\p{L})");
    private static final java.util.regex.Pattern SEPARATOR =
            java.util.regex.Pattern.compile("[\\p{P}\\p{Z}\\s~～]+");

    private static final java.util.regex.Pattern SPACES =
            java.util.regex.Pattern.compile("[\\s\\p{Z}]+");
    private static String cleanLine(String line) {
        if(line.indexOf('\'')>=0||line.indexOf('’')>=0)
            line=APOSTROPHE.matcher(line).replaceAll("");
        return SEPARATOR.matcher(line).replaceAll(" ").trim();
    }
    static String cleanSrt(String serialized) {
        StringBuilder result = new StringBuilder();
        int number = 0;
        for (String block : serialized.split(NL + NL)) {
            String[] lines = block.split(NL);
            boolean started = false;
            for (int i = 2; i < lines.length; i++) {
                String body = cleanLine(lines[i]);
                if (body.isEmpty()) continue;
                if (!started) {
                    result.append(++number).append(NL).append(lines[1]).append(NL);
                    started = true;
                }
                result.append(body).append(NL);
            }
            if (started) result.append(NL);
        }
        return result.toString();
    }

    /** Keeps ASR order. Encode this result as UTF-8 when writing the file. */
    public static String srt(List<Cue> cues) { return render(cues,false); }
    static String export(List<Cue> cues) { return render(cues,true); }
    private static String render(List<Cue> cues,boolean clean) {
        List<Cue> items = new ArrayList<>();
        for (Cue c : cues) {
            if (c == null) continue;
            String text = SPACES.matcher(c.text).replaceAll(" ").trim();
            if (text.isEmpty()) continue;
            long from = Math.max(0, c.startMs);
            long to = Math.max(from + 1, c.endMs);
            // Recover very short fragments only across adjacent speech, never a long pause.
            if (!items.isEmpty()) {
                Cue prev = items.get(items.size() - 1);
                if (from >= prev.startMs && from - prev.endMs <= 180 &&
                        "？?！!。".indexOf(prev.text.charAt(prev.text.length()-1))<0 &&
                        Math.max(to, prev.endMs) - prev.startMs <= 4200 &&
                        (prev.endMs - prev.startMs < MIN_MS || to - from < MIN_MS) &&
                        prev.text.length() + text.length() <= ROW) {
                    boolean space = asciiWord(prev.text.codePointBefore(prev.text.length()))
                            && asciiWord(text.codePointAt(0));
                    items.set(items.size() - 1, new Cue(prev.startMs, Math.max(prev.endMs, to),
                            prev.text + (space ? " " : "") + text));
                    continue;
                }
            }
            items.add(new Cue(from, to, text));
        }

        StringBuilder out = new StringBuilder();
        long end = 0;
        int number = 1;
        BreakIterator chars=BreakIterator.getCharacterInstance(Locale.ROOT);
        for (int i = 0; i < items.size(); i++) {
            Cue cue = items.get(i);
            long start = Math.max(cue.startMs, end);
            end = Math.max(start + 1, cue.endMs);
            if (i + 1 < items.size()) {
                long next = items.get(i + 1).startMs;
                if (next > start) end = Math.min(next, Math.max(end, start + MIN_MS));
            }
            Caption line = new Caption(cue.text,chars);
            int n = line.last;
            long duration = end - start;
            // Avoid both a wall of text and a series of unreadably short flashes.
            int widthParts = (line.width[n] + 2 * ROW - 1) / (2 * ROW);
            int timeParts = (int) Math.min(line.width[n] / 18, 1 + (duration - 1) / 7000);
            int parts = (int) Math.min(Math.max(widthParts, timeParts), Math.max(1, duration / MIN_MS));
            int a = 0;
            for (int remaining = parts; remaining > 0; remaining--) {
                int b = remaining == 1 ? n : line.cut(a, n, remaining);
                long stop = end;
                if (remaining > 1) {
                    double share = (line.width[b] - line.width[a]) / (double) (line.width[n] - line.width[a]);
                    stop = start + Math.round(share * (end - start));
                    stop = Math.min(end - (remaining - 1L) * MIN_MS, Math.max(start + MIN_MS, stop));
                }
                String first="",last;
                boolean wrap=line.width[b] - line.width[a] > ROW;
                if (wrap) {
                    int split = line.cut(a, b, 2);
                    first=line.part(a,split);
                    a=split;
                }
                last=line.part(a,b);
                if(clean){
                    if(last.isEmpty()||(wrap&&first.isEmpty()))return cleanSrt(srt(cues));
                    if(!first.isEmpty())first=cleanLine(first);
                    last=cleanLine(last);
                }
                if(!clean||!first.isEmpty()||!last.isEmpty()){
                    out.append(number++).append(NL).append(stamp(start)).append(" --> ")
                        .append(stamp(stop)).append(NL);
                    if(!first.isEmpty()||(!clean&&wrap))out.append(first).append(NL);
                    if(!last.isEmpty()||!clean)out.append(last).append(NL);
                    out.append(NL);
                }
                a = b;
                start = stop;
            }
        }
        return out.toString();
    }

    static String stamp(long ms) {
        long hours=ms/3600000;
        int m=(int)(ms/60000%60),s=(int)(ms/1000%60),f=(int)(ms%1000);
        StringBuilder out=new StringBuilder(12);
        if(hours<10)out.append('0');
        out.append(hours).append(':');
        if(m<10)out.append('0');
        out.append(m).append(':');
        if(s<10)out.append('0');
        out.append(s).append(',');
        if(f<100)out.append('0');
        if(f<10)out.append('0');
        return out.append(f).toString();
    }

    private static boolean asciiWord(int cp) {
        return cp < 128 && Character.isLetterOrDigit(cp);
    }

    private static final class Caption {
        final String text;
        final int[] offsets, width;
        int last;

        Caption(String text,BreakIterator chars) {
            this.text = text;
            offsets = new int[text.length() + 1];
            width = new int[offsets.length];
            chars.setText(text);
            for (int p = chars.next(); p != BreakIterator.DONE; p = chars.next()) {
                int cp = text.codePointAt(offsets[last]);
                width[last + 1] = width[last] + (cp < 128 ? 1 : 2);
                offsets[++last] = p;
            }
        }

        String part(int from, int to) {
            return text.substring(offsets[from], offsets[to]).trim();
        }

        // Prefer a nearby clause or word boundary without orphaning punctuation.
        int cut(int from, int to, int count) {
            int target = width[from] + (width[to] - width[from]) / count;
            int best = from + 1;
            int cost = Integer.MAX_VALUE;
            for (int k = best; k <= to - count + 1; k++) {
                int l = text.codePointBefore(offsets[k]), r = text.codePointAt(offsets[k]);
                int d = width[k] - target;
                if (d > 18) break;
                if (d < -18 || r == ' ') continue;
                int score = d * d;
                if ("。！？!?；;".indexOf(l) >= 0) score -= 42;
                else if ("，、：,: ".indexOf(l) >= 0) score -= 22;
                if (asciiWord(l) && asciiWord(r)) score += 100;
                if ("。，、？！：；,.?!:;）》】」』”’".indexOf(r) >= 0 ||
                        "（《【「『“‘".indexOf(l) >= 0 || l == 0x200d || r == 0x200d) score += 300;
                if (score < cost) { best = k; cost = score; }
            }
            return best;
        }
    }
}
