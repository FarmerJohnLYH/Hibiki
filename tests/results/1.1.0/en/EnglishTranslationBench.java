package app.hibiki;
import java.nio.file.Files;
import java.nio.file.Paths;
public final class EnglishTranslationBench {
    public static void main(String[] args) throws Exception {
        try(NativeMt mt=new NativeMt(args[0],0,2)) {
            for(String row:Files.readAllLines(Paths.get(args[1]))){
                String[] r=row.split("\t",2);
                long start=System.nanoTime();
                String zh=mt.translateEnglish(r[1]);
                System.err.println(r[0]+"\t"+(System.nanoTime()-start)/1e6);
                System.out.println(r[0]+"\t"+zh);
            }
        }
    }
}
