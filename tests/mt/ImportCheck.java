package app.hibiki;
import java.io.*;
public class ImportCheck {
    public static void main(String[] args) throws Exception {
        for(String path:args){
            Gguf.Family type=Gguf.inspect(new File(path));
            try(NativeMt mt=new NativeMt(path,type,2)){
                String s=mt.translate("猫が好きです。");
                System.out.println(type+" "+s);
                if(!s.contains("猫")||!s.contains("喜欢"))throw new AssertionError();
                System.out.println(mt.translate("明日は雨が降りません。"));
            }
        }
    }
}
