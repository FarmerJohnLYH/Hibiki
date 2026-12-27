package app.hibiki;

import java.nio.file.*;
import java.util.*;

public class ExportBench {
    public static void main(String[] args)throws Exception{
        Random rng=new Random(131);
        String[] parts={"你好","日本語","don't","…","？！","’","\r\n"," ","x","e\u0301","👨‍👩‍👦","~","９","。","、","   "};
        List<Cue> cues=new ArrayList<>();
        long t=359999900;
        for(int i=0;i<10000;i++){
            StringBuilder b=new StringBuilder();
            for(int j=rng.nextInt(65);j>0;j--)b.append(parts[rng.nextInt(parts.length)]);
            cues.add(new Cue(t,t+rng.nextInt(18000),b.toString()));
            t+=rng.nextInt(9000);
        }
        String raw=Subtitles.srt(cues);
        Files.write(Paths.get(args[0]+".raw"),raw.getBytes("UTF-8"));
        String expected=Subtitles.cleanSrt(raw);
        long[] ns=new long[7];
        for(int i=-4;i<ns.length;i++){
            long start=System.nanoTime();
            String actual=Subtitles.export(cues);
            long elapsed=System.nanoTime()-start;
            if(!actual.equals(expected))throw new AssertionError("export changed");
            if(i>=0)ns[i]=elapsed;
        }
        Files.write(Paths.get(args[0]+".srt"),expected.getBytes("UTF-8"));
        Arrays.sort(ns);
        System.out.println(args[0]+" median ms "+ns[3]/1e6);
    }
}
