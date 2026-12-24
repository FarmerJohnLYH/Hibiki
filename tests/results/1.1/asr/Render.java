package app.hibiki;
import java.nio.file.*;
import java.util.*;
public final class Render {
    public static void main(String[] args)throws Exception{
        List<Cue> cues = new ArrayList<>();
        for(String line:Files.readAllLines(Paths.get(args[0]))){
            String[] x=line.split("\t",4);
            if(x[0].equals("ALL"))cues.add(new Cue(Long.parseLong(x[1]),Long.parseLong(x[2]),x[3]));
        }
        if(cues.isEmpty())throw new AssertionError("No captions");
        Files.write(Paths.get(args[1]),Subtitles.srt(cues).getBytes("UTF-8"));
        List<Cue> joined=Phrases.join(cues);
        Files.write(Paths.get(args[2]),Subtitles.srt(joined).getBytes("UTF-8"));
        System.out.println(cues.size()+" initial cues, "+joined.size()+" joined");
    }
}
