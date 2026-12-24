package app.hibiki;

import android.content.Context;
import android.net.Uri;
import android.os.CancellationSignal;
import android.content.res.AssetFileDescriptor;
import java.io.*;
import java.nio.file.*;
import java.util.regex.Pattern;

/** Only one private model. Commit by same-volume rename after a successful offline trial. */
final class Models {
    private static final long RESERVE=128L<<20;
    private static final Pattern KANA=Pattern.compile("[ぁ-ゖァ-ヺ]");
    static volatile Thread worker;
    static volatile CancellationSignal signal;
    static volatile InputStream opened;
    static void cancel(){
        Thread t=worker;
        if(t==null)return;
        CancellationSignal token=signal;
        InputStream in=opened;
        t.interrupt();
        new Thread(()->{
            if(token!=null)token.cancel();
            if(in!=null)try{in.close();}catch(Exception ignored){}
        },"stop-import").start();
    }
    static volatile String status="",notice="";
    static volatile String label;
    static File current(Context c){return new File(c.getNoBackupFilesDir(),"translation.gguf");}
    static File staging(Context c){return new File(c.getNoBackupFilesDir(),"translation.part");}
    static boolean active(Context c){return current(c).isFile();}
    static boolean reset(Context c){
        File f=current(c);
        if(f.exists()&&!f.delete())return false;
        label=null;
        return true;
    }
    static void clean(Context c){
        if(worker==null)staging(c).delete();
    }
    static void check()throws InterruptedException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
    static void copy(InputStream stream,File part)throws IOException,InterruptedException{
        if(stream==null)throw new IOException("无法读取模型文件。");
        long free=Math.max(0,part.getParentFile().getUsableSpace()-RESERVE);
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(stream,65536));
            FileOutputStream output=new FileOutputStream(part)){
            byte[] buf=new byte[262144];
            input.readFully(buf,0,4);
            if(buf[0]!='G'||buf[1]!='G'||buf[2]!='U'||buf[3]!='F')throw new IOException("请选择单个 GGUF 文件。");
            output.write(buf,0,4);
            long size=4,next=0;
            for(int count;(count=input.read(buf))!=-1;){
                check();
                size+=count;
                if(size>Gguf.MAX)throw new IOException("模型超过 8 GiB，请选择较小的量化版本。");
                if(size>free)throw new IOException("存储空间不足，请腾出空间再导入。");
                output.write(buf,0,count);
                if(size>=next){status="已复制 "+(size>>20)+" MiB";next=size+(8<<20);}
            }
            output.getFD().sync();
        }
    }
    static boolean passes(String text){
        return text!=null&&text.length()<=32&&!KANA.matcher(text).find()&&text.contains("猫")
            &&(text.contains("喜欢")||text.contains("喜歡")||text.contains("爱")||text.contains("愛"))
            &&!text.matches(".*[不没无别沒無別].*");
    }
    static boolean negation(String text){
        return text!=null&&text.length()<=32&&!KANA.matcher(text).find()&&text.contains("雨")&&
            (text.contains("明天")||text.contains("明日"))&&text.matches(".*[不没无沒無].*");
    }
    interface Factory {Mt open(File f,Gguf.Family family)throws Exception;}
    static Gguf.Family verify(File part,File target,Factory factory)throws Exception{
        return verify(part,target,factory,false);
    }
    static Gguf.Family verify(File part,File target,Factory factory,boolean english)throws Exception{
        check();
        Gguf.Family family=Gguf.inspect(part);
        status=family.label+"  ·  正在试译";
        try(Mt t=factory.open(part,family)){
            if(!passes(english?t.translateEnglish("I like cats."):t.translate("猫が好きです。"))||
               !negation(english?t.translateEnglish("It will not rain tomorrow."):t.translate("明日は雨が降りません。")))throw new IOException("中文试译未通过，已保留原模型。");
        }
        check();
        Files.move(part.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        return family;
    }
    static void start(Context source,Uri uri){start(source,uri,false);}
    static void start(Context source,Uri uri,boolean english){
        start(source,uri,english,-1);
    }
    static void start(Context source,Uri uri,boolean english,int pack){
        if(worker!=null)return;
        Context app=source.getApplicationContext();
        status="正在复制模型";notice="";
        signal=new CancellationSignal();
        worker=new Thread(()->{
            File part=staging(app);
            try{
                try(AssetFileDescriptor asset=app.getContentResolver().openAssetFileDescriptor(uri,"r",signal)){
                    if(asset==null)throw new IOException();
                    if(asset.getLength()>Gguf.MAX)throw new IOException("模型超过 8 GiB，请选择较小的量化版本。");
                    try(InputStream in=asset.createInputStream()){
                        opened=in;
                        check();
                        if(pack>=0){
                            status="正在导入并校验模型";
                            HaasFiles.pack(pack).ingest(app.getNoBackupFilesDir(),in);
                            ModelDownload.partial(app.getNoBackupFilesDir(),pack).delete();
                            notice="模型已就绪";
                            return;
                        }
                        copy(in,part);
                    }finally{opened=null;}
                }
                check();
                status="正在检查模型";
                label=verify(part,current(app),(f,type)->RemoteMt.load(app,f,type),english).label;
                notice="已切换到 "+label;
            }catch(InterruptedException e){notice="已取消导入，原模型保持不变。";}
            catch(Throwable e){
                String s=e.getMessage();
                notice=(Thread.currentThread().isInterrupted()||signal.isCanceled())?"已取消导入，原模型保持不变。":e instanceof IOException&&s!=null&&s.matches("^[一-龥].{0,64}。$")?s:"导入失败，已保留原模型。请检查格式和可用内存。";
            }finally{part.delete();signal=null;worker=null;}
        },"import-model");
        worker.start();
    }
}
