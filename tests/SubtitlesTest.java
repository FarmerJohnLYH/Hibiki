package app.hibiki;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

public class SubtitlesTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static final Pattern TIME = Pattern.compile("(\\d{2,}):(\\d{2}):(\\d{2}),(\\d{3})");
    private static long ms(String text) {
        Matcher match = TIME.matcher(text);
        check(match.matches(), text);
        long t = Long.parseLong(match.group(1));
        t = t * 60 + Long.parseLong(match.group(2));
        t = t * 60 + Long.parseLong(match.group(3));
        return t * 1000 + Long.parseLong(match.group(4));
    }
    private static String compact(String s) { return s.replaceAll("[\\s\\p{Z}]+", ""); }
    private static int verify(List<Cue> cues, int minDuration) {
        String s = Subtitles.srt(cues);
        check(s.equals(new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)), "utf8");
        check(s.replace("\r\n", "").indexOf('\n') < 0 && s.endsWith("\r\n\r\n"), "CRLF");
        StringBuilder input = new StringBuilder(), output = new StringBuilder();
        for (Cue c : cues) if (c != null) input.append(c.text);
        long prev = 0;
        int index = 0;
        for (String block : s.split("\r\n\r\n")) {
            String[] lines = block.split("\r\n");
            check(lines.length == 3 || lines.length == 4, block);
            check(Integer.toString(++index).equals(lines[0]), "cue index");
            String[] pair = lines[1].split(" --> ");
            long a = ms(pair[0]), b = ms(pair[1]);
            check(a >= prev && b - a >= minDuration, lines[1]);
            prev = b;
            for (int i = 2; i < lines.length; i++) {
                check(lines[i].length() > 0 && lines[i].trim().equals(lines[i]), "padding");
                output.append(lines[i]);
            }
        }
        check(compact(input.toString()).equals(compact(output.toString())), "text loss");
        return index;
    }
    public static void main(String[] args) {
        String timing = "00:00:01,234 --> 00:00:02,567\r\n";
        String export = Subtitles.cleanSrt("1\r\n"+timing+"……！？\r\n\r\n2\r\n"+timing+
                "「你好！」 世界。コーヒー、どう？\r\nDon't—stop,now! 3.14～\r\n\r\n");
        check(export.equals("1\r\n"+timing+"你好 世界 コーヒー どう\r\nDont stop now 3 14\r\n\r\n"), export);
        check(Subtitles.cleanSrt(export).equals(export), "repeat export");
        Locale.setDefault(new Locale("ar"));
        check(Subtitles.srt(Arrays.asList(null, new Cue(1, 9, "　 \t"))).isEmpty(), "blank cue");
        long a = 100L * 3600000 + 59 * 60000 + 59999;
        String expected = "1\r\n100:59:59,999 --> 101:00:00,000\r\n你好！\r\n\r\n";
        check(expected.equals(Subtitles.srt(Collections.singletonList(new Cue(a, a + 1, "你好！")))), "rollover");
        List<Cue> shortCues = Arrays.asList(new Cue(0, 200, "你"), new Cue(210, 1800, "好。"));
        check(Subtitles.srt(shortCues).endsWith("你好。\r\n\r\n"), "gapless CJK");
        check(verify(shortCues, 650) == 1, "tiny merge");
        verify(Arrays.asList(new Cue(-1, 1700, "第一"), new Cue(1300, 3500, "第二"),
                new Cue(6100, 5900, "倒置"), new Cue(6100, 6600, "相同")), 1);
        String paragraph = "今天天气很好，我想沿着海边散步。到达咖啡厅之后，我们一起讨论了语音识别的问题，接着坐公交回家。";
        check(verify(Collections.singletonList(new Cue(123, 15899, paragraph)), 650) >= 2, "split");
        String mixed = "中文，日语です。 English 123, e\u0301. 🥡 𠮷 🎧\n你好！";
        List<Cue> many = new ArrayList<>();
        for (int i = 0; i < 2500; i++)
            many.add(new Cue(i * 60000L, i * 60000L + 16000, mixed + mixed + mixed));
        verify(many, 650);
        System.out.println("Subtitles: OK (timestamps, UTF-8, CRLF, bilingual text, 2500-cue stress case)");
    }
}
