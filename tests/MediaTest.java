package app.hibiki;
import java.io.*;
import java.lang.reflect.*;
public class MediaTest {
    static void test(String name,boolean english,int frequency)throws Exception{
        try(FileInputStream file=new FileInputStream(name)){
            Field field=FileDescriptor.class.getDeclaredField("fd");
            field.setAccessible(true);
            class Meter implements AudioDecoder.Sink {
                int n,cross;float prev;double power;
                public void write(float[] a,int size){
                    for(int i=0;i<size;i++){
                        float x=a[i];power+=x*x;
                        if(x < -.01f)prev=-1; if(prev<0 && x>.01f){cross++;prev=1;}
                        n++;
                    }
                }
            }
            Meter m=new Meter();
            AudioDecoder.Timeline t=new AudioDecoder.Timeline(m);
            int skip=name.endsWith(".slice")?32:0;
            try{
                AudioDecoder.Software.decode(field.getInt(file.getFD()),skip,file.getChannel().size()-skip,english,t);
                t.finish();
            }catch(IOException ex){if(frequency==0)return;throw ex;}
            if(frequency==0||Math.abs(m.n-32000)>3200||Math.abs(m.cross-frequency*2)>frequency*.15||!(m.power/m.n>.0001))
                throw new AssertionError(name+" samples="+m.n+" crossings="+m.cross);
        }
    }
    public static void main(String[] args)throws Exception{
        int failed=0;
        for(String f:args)try{
            test(f,false,f.contains("reject-")?0:440);
            if(f.contains("dual-"))test(f,true,880);
            System.out.println("PASS "+f);
        }catch(Throwable e){System.out.println("FAIL "+f+" "+e);failed++;}
        if(failed>0)throw new AssertionError(failed);
    }
}
