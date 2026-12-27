package app.hibiki;

import java.nio.file.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Same per-video translation entry points, independently run with 1.3.2 and 1.3.3. */
public final class BatchReview {
    public static void main(String[] args)throws Exception{
        List<String> cases=Files.readAllLines(Paths.get("tests/translation/cases.tsv"),StandardCharsets.UTF_8);
        for(boolean english:new boolean[]{false,true}){
            List<Cue> lines=new ArrayList<>();
            for(String row:cases.subList(1,cases.size())){
                String s=row.split("\t",-1)[english?2:1];
                lines.add(new Cue(0,1000,s));
            }
            // Duplicate, retry-style jump, long split and non-full final group.
            lines.add(lines.get(0));
            lines.add(new Cue(0,1000,english?"I didn't say it was impossible.":"絶対に行かないでください。"));
            lines.add(new Cue(0,1000,(english?"Take the next train. ":"次の電車に乗ってください。").repeat(14)));
            Map<String,String> cache=new LinkedHashMap<>();
            try(NativeMt engine=new NativeMt(args[0],0,4)){
                for(int i=0;i<lines.size();i++){
                    String raw=lines.get(i).text;
                    String source=english?raw:Phrases.forTranslation(raw);
                    String result=cache.get(source);
                    if(result==null){
                        if(!Boolean.getBoolean("hibiki.serial"))MtLookahead.prepare(engine,lines,i,english,cache);
                        result=english?engine.translateEnglish(source):engine.translate(source);
                        if(result.isEmpty())throw new AssertionError("blank "+i);
                        cache.put(source,result);
                    }
                    System.out.println((english?"en":"ja")+"\t"+i+"\t"+result);
                }
            }
        }
    }
}
