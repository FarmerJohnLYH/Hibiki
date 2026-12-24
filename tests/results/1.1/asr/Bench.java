package app.hibiki;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
public class Bench {
    public static void main(String[] args)throws Exception{
        long st=System.nanoTime();
        try(Asr asr = new Asr(null,args[0])){
            System.err.printf("load\t%d%n",(System.nanoTime()-st)/1000000);
            for(String l:Files.readAllLines(Paths.get(args[1]))){
                String[] row=l.split("\t");byte[] b=Files.readAllBytes(Paths.get(row[1]));
                float[] x=new float[b.length/4];
                ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(x);
                List<Cue> out=new ArrayList<>();long offset=3456789L;
                st=System.nanoTime();
                for(int a=0;a<x.length;){
                    int end=Math.min(x.length,a+120*16000);
                    if(end==a+120*16000){
                        int limit=end;double best=Double.POSITIVE_INFINITY;
                        for(int k=limit-64000;k+1600<=limit;k+=1600){
                            double power=0;for(int p=k;p<k+1600;p++)power+=x[p]*x[p];
                            if(power<best){best=power;end=k+800;}
                        }
                    }
                    out.addAll(asr.recognize(Arrays.copyOfRange(x,a,end),offset+a/16));
                    a=end;
                }
                long last=offset;
                for(Cue c:out){
                    if(c.startMs<last||c.endMs<=c.startMs||c.endMs>offset+(x.length+15L)/16||c.text.trim().isEmpty()) throw new AssertionError(row[0]);
                    last=c.endMs;
                    System.out.println(row[0]+"\t"+(c.startMs-offset)+"\t"+(c.endMs-offset)+"\t"+c.text);
                }
                if(row[0].equals("ALL")){
                    List<Cue> shifted=new ArrayList<>();
                    for(Cue c:out)shifted.add(new Cue(c.startMs-offset,c.endMs-offset,c.text));
                    Files.write(Paths.get(args[2]),Subtitles.srt(shifted).getBytes("UTF-8"));
                }
                System.err.printf("%s\t%d\t%d\t%d%n",row[0],x.length,out.size(),(System.nanoTime()-st)/1000000);
            }
            Thread.currentThread().interrupt();
            try{asr.recognize(new float[0],0);throw new AssertionError("cancellation");}
            catch(InterruptedException expected){Thread.interrupted();}
            asr.close();
            try{asr.recognize(new float[0],0);throw new AssertionError("closed");}
            catch(IllegalStateException expected){}
        }
        System.err.println("PASS");
    }
}
