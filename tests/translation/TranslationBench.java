package app.hibiki;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Headless test. Calls the Android app's actual translation entry points with no ASR. */
public final class TranslationBench {
    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        List<String> rows=Files.readAllLines(Path.of(args[1]));
        boolean builtin=args[2].equals("builtin");
        long t=System.nanoTime();
        try(NativeMt mt=builtin ? new NativeMt(args[0],0L,3)
                        : new NativeMt(args[0],Gguf.inspect(new File(args[0])),3)){
            System.out.printf("LOAD\t%.4f%n",(System.nanoTime()-t)*1e-9);
            mt.translate("今日はここまでにしよう。");
            mt.translateEnglish("It's a nice day today.");
            for(int i=1;i<rows.size();i++){
                String[] r=rows.get(i).split("\t",-1);
                for(int pass=0;pass<2;pass++){
                    boolean en=(i+pass)%2==0;
                    long start=System.nanoTime();
                    String s=en?mt.translateEnglish(r[2]):mt.translate(r[1]);
                    double sec=(System.nanoTime()-start)*1e-9;
                    System.out.printf("%s\t%s\t%.6f\t%s%n",r[0],en?"en":"ja",sec,s.replaceAll("[\\t\\r\\n]"," "));
                }
            }
        }
    }
}
