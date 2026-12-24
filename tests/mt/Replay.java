package app.hibiki;
import java.io.*;
import java.util.*;
public final class Replay {
    public static void main(String[] args) throws Exception {
        long start=System.nanoTime();
        try(NativeMt mt=new NativeMt(args[0],Long.parseLong(args[1]),Integer.parseInt(args[2]))){
            System.err.printf(Locale.ROOT,"load %.3f%n",(System.nanoTime()-start)/1e9);
            BufferedReader reader=new BufferedReader(new InputStreamReader(System.in,"UTF-8"));
            String s;int n=0;
            while((s=reader.readLine())!=null){
                long t=System.nanoTime();
                String z=mt.translate(s);
                System.out.println(z);
                System.err.printf(Locale.ROOT,"%d %d %d %.3f%n",++n,s.length(),z.length(),(System.nanoTime()-t)/1e9);
            }
        }
    }
}
