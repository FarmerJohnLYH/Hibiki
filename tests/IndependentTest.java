package app.hibiki;
import java.io.*;
import java.util.*;
public class IndependentTest {
    public static void main(String[] args)throws Exception{
        assert !Language.infer("【中字】ABC-123 FIRST IMPRESSION 日本語.mp4",true);
        assert !Language.infer("【中字】ABC-123 FIRST IMPRESSION 天使.mp4",true);
        assert Language.infer("The Most Interesting Story.mkv",false);
        assert Language.infer("example.eng.mp4",false);
        assert !Language.infer("これはテストです.avi",true);
        String input="\ufeff1\r\n00:00:01,250 --> 00:00:02,000\r\nこんにちは\r\n世界\r\n\r\n2\r\n01:00:00,000 --> 01:00:05,333\r\nHello";
        List<Cue> cues=SrtInput.read(new ByteArrayInputStream(input.getBytes("UTF-8")));
        assert cues.size()==2&&cues.get(0).text.equals("こんにちは 世界");
        assert SrtInput.write(cues).contains("01:00:00,000 --> 01:00:05,333");
        assert SrtInput.output("a.b.srt").equals("a.b.zh.srt");
        assert Rates.speed(5000,2500).endsWith("2.00×");
        assert Rates.download(3000000,2000).endsWith("1.50 MB/s");
        for(String bad:new String[]{"","123","1\n00:00:02,000 --> 00:00:01,000\nx"}){
            try{SrtInput.read(new ByteArrayInputStream(bad.getBytes()));throw new AssertionError();}
            catch(IOException expected){}
        }
        System.out.println("SRT and rates OK");
    }
}
