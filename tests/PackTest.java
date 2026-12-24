package app.hibiki;
import java.io.*;
public class PackTest {
    public static void main(String[] args)throws Exception{
        File root=new File("out/check-models");
        root.mkdirs();
        for(int i=0;i<3;i++){
            HaasFiles pack=HaasFiles.pack(i);
            try{pack.ingest(root,new ByteArrayInputStream(new byte[20]));throw new AssertionError();}
            catch(IOException ok){}
            try(InputStream in=new FileInputStream("out/"+args[i])){pack.ingest(root,in);}
            System.out.println("Verified "+args[i]);
        }
    }
}
