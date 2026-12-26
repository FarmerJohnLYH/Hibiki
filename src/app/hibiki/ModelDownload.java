package app.hibiki;

import android.content.Context;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

/** Only called from an explicit user gesture. Keep partial files in private storage across process restarts. */
final class ModelDownload {
    static final String[] names={"ASR-ja.zip","ASR-en.zip","Hy-MT3.gguf"};
    static final long[] sizes={689245780L,70350719L,1348432160L};
    private static final String base="https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.2/";
    static boolean missing(Context c,int i){
        return !(i==2&&Models.active(c))&&!HaasFiles.pack(i).ready(c);
    }
    static volatile int progress;
    static File partial(File dir,int i){return new File(dir,names[i]+".download");}
    static String button(Context c,int i){
        long saved=partial(c.getNoBackupFilesDir(),i).length();
        String label=new String[]{"日语识别","英语识别","中文翻译"}[i];
        return saved>0&&saved<=sizes[i]?"继续下载"+label+" · "+(saved*100/sizes[i])+"%":
            "下载"+label+" · "+((sizes[i]+999999)/1000000)+" MB";
    }
    static void start(Context c,int index){
        if(Models.worker!=null)return;
        Context app=c.getApplicationContext();
        progress=0;Models.status="正在连接 GitHub";Models.notice="";
        Models.signal=new android.os.CancellationSignal();
        Models.worker=new Thread(()->{
            try{
                Models.check();
                if(!HaasFiles.pack(index).ready(app))fetch(app.getNoBackupFilesDir(),index);
                Models.notice="已导入 "+names[index];
            }catch(Exception e){
                android.util.Log.w("Hibiki","Download stopped: "+e.getClass().getSimpleName()+" "+e.getStackTrace()[0]);
                Models.notice=Thread.currentThread().isInterrupted()||e instanceof InterruptedException||Models.signal.isCanceled()
                    ?"已暂停，点击继续下载。":"space".equals(e.getMessage())?"空间不足，请清理后继续下载。":"下载或校验失败，请检查网络和存储，或手动导入。";
            }finally{Models.opened=null;Models.signal=null;Models.worker=null;}
        },"model-download");
        try{
            if(c.startForegroundService(new android.content.Intent(c,DownloadService.class))==null)throw new IllegalStateException();
        }catch(RuntimeException e){
            Models.signal=null;Models.worker=null;Models.notice="请在应用内重试下载";
        }
    }
    static void update(int i,long count){
        progress=(int)(count*100/sizes[i]);
        Models.status=names[i]+" · "+progress+"%";
    }
    static void fetch(File dir,int i)throws Exception{
        File part=partial(dir,i);
        if(part.length()>sizes[i])java.nio.file.Files.delete(part.toPath());
        long saved=part.length();
        update(i,saved);
        if(dir.getUsableSpace()<sizes[i]-saved+(i==2?0:sizes[i])+(64L<<20)){
            throw new IOException("space");
        }
        if(saved<sizes[i])transfer(part,i,saved);
        Models.check();
        if(part.length()!=sizes[i])throw new IOException();
        Models.status=names[i]+" · 100% · 正在校验";
        try{
            if(i==2)HaasFiles.installTranslation(dir,part);
            else try(InputStream in=new FileInputStream(part)){HaasFiles.pack(i).ingest(dir,in);}
        }catch(IOException bad){
            if(!Thread.currentThread().isInterrupted())part.delete();
            throw bad;
        }
        part.delete();
    }
    private static void transfer(File part,int i,long saved)throws Exception{
        URL url=new URL(base+names[i]);

        for(int hop=0;hop<5;hop++){
            Models.check();
            String h=url.getHost();
            if(!"https".equals(url.getProtocol())||!(h.equals("github.com")||h.endsWith(".githubusercontent.com")))throw new IOException();
            HttpsURLConnection http=(HttpsURLConnection)url.openConnection();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(20000);http.setReadTimeout(45000);
            http.setRequestProperty("Accept-Encoding","identity");
            http.setUseCaches(false);
            if(saved>0)http.setRequestProperty("Range","bytes="+saved+"-");
            try{
                int code=http.getResponseCode();
                android.util.Log.i("Hibiki",h+" HTTP "+code);
                if(code>=300&&code<400){url=new URL(url,http.getHeaderField("Location"));continue;}
                if(code==206){
                    String range="bytes "+saved+"-"+(sizes[i]-1)+"/"+sizes[i];
                    if(!range.equals(http.getHeaderField("Content-Range")))throw new IOException();
                    android.util.Log.i("Hibiki","HTTP 206 resume offset="+saved);
                }else if(code==200)saved=0;
                else throw new IOException();
                long length=http.getContentLengthLong();
                if(length>=0&&length!=sizes[i]-saved)throw new IOException();
                Models.check();
                try(InputStream in=http.getInputStream();FileOutputStream out=new FileOutputStream(part,saved>0)){
                    Models.opened=in;
                    byte[] buf=new byte[131072];
                    long count=saved,baseBytes=saved,since=android.os.SystemClock.elapsedRealtime();
                    String rate="";
                    while(count<sizes[i]){
                        Models.check();
                        int n=in.read(buf,0,(int)Math.min(buf.length,sizes[i]-count));
                        if(n<0)throw new EOFException();
                        out.write(buf,0,n);
                        count+=n;
                        long now=android.os.SystemClock.elapsedRealtime();
                        if(now-since>=1000){
                            rate=Rates.download(count-baseBytes,now-since);
                            since=now;baseBytes=count;
                        }
                        progress=(int)(count*100/sizes[i]);
                        Models.status=names[i]+" · "+progress+"%"+rate;
                    }
                    out.getFD().sync();
                    return;
                }finally{Models.opened=null;}
            }finally{http.disconnect();}
        }
        throw new IOException();
    }
}
