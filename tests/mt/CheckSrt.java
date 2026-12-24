package app.hibiki;
import java.nio.file.*;
import java.util.*;
public final class CheckSrt {
 public static void main(String[] args)throws Exception{
   Map<String,List<Cue>> clips=new LinkedHashMap<>();
   for(String line:Files.readAllLines(Paths.get(args[0]))){
     String[] v=line.split("\\t",5);
     if(v[4].trim().isEmpty())throw new AssertionError("empty translation");
     clips.computeIfAbsent(v[0],k->new ArrayList<>()).add(new Cue(Long.parseLong(v[1]),Long.parseLong(v[2]),v[4]));
   }
   Path base=Files.createDirectories(Paths.get(args[1]));
   int total=0;
   for(Map.Entry<String,List<Cue>> e:clips.entrySet()){
     if(!e.getKey().matches("[0-9A-Za-z_-]+"))throw new IllegalArgumentException("clip id");
     String s=Subtitles.srt(e.getValue()),prior="00:00:00,000";
     StringBuilder before=new StringBuilder(),after=new StringBuilder();
     for(Cue c:e.getValue())before.append(c.text);
     for(String block:s.split("\r\n\r\n")){
       String[] lines=block.split("\r\n");
       if(lines.length<3||lines.length>4)throw new AssertionError("line count");
       String[] t=lines[1].split(" --> ");
       if(t[0].compareTo(t[1])>=0||prior.compareTo(t[0])>0)throw new AssertionError("time order");
       prior=t[1];total++;
       for(int i=2;i<lines.length;i++)after.append(lines[i]);
     }
     if(!before.toString().replaceAll("\\s","").equals(after.toString().replaceAll("\\s","")))throw new AssertionError("omission");
     Files.write(base.resolve(e.getKey()+".srt"),s.getBytes("UTF-8"));
   }
   System.out.println("Exported "+clips.size()+" SRT, "+total+" cues. No missing text or timing conflicts.");
 }
}
