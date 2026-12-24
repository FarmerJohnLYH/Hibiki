package app.hibiki;
import java.nio.file.*;
import java.util.*;
/** Recreate exact utterances from the recognizer's raw, timed cues. */
public final class CheckJoins {
 public static void main(String[] args)throws Exception{
   Map<String,List<Cue>> clips=new LinkedHashMap<>();
   for(String line:Files.readAllLines(Paths.get(args[0]))){
     String[] v=line.split("\\t",4);
     clips.computeIfAbsent(v[0],k->new ArrayList<>()).add(new Cue(Long.parseLong(v[1]),Long.parseLong(v[2]),v[3]));
   }
   for(Map.Entry<String,List<Cue>> e:clips.entrySet())
     for(Cue c:Phrases.join(e.getValue()))
       System.out.println(e.getKey()+"\t"+c.startMs+"\t"+c.endMs+"\t"+c.text);
 }
}
