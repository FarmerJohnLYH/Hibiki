package app.hibiki;

import android.content.Context;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

/** Only called from an explicit user gesture. Streams straight into the checked private staging area. */
final class ModelDownload {
    static final String[] names={"ASR-ja.zip","ASR-en.zip","Hy-MT3.gguf"};
    static final long[] sizes={689245780L,70350719L,1348432160L};
    private static final String base="https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.2/";
    static boolean missing(Context c,int i){
        return !(i==2&&Models.active(c))&&!HaasFiles.pack(i).ready(c);
    }
    static long needed(Context c,boolean en){
        int i=en?1:0;
        return (missing(c,i)?sizes[i]:0)+(missing(c,2)?sizes[2]:0);
    }
    static String button(long bytes){
        return "一键下载 · "+((bytes+999999)/1000000)+" MB";
    }
    static void start(Context c,boolean en){
        if(Models.worker!=null)return;
        Context app=c.getApplicationContext();
        Models.status="正在连接 GitHub";Models.notice="";
        Models.signal=new android.os.CancellationSignal();
        Models.worker=new Thread(()->{
            try{
                if(app.getNoBackupFilesDir().getUsableSpace()<needed(app,en)+(128L<<20)){
                    Models.notice="空间不足，请清理存储后重试。";return;
                }
                for(int i:new int[]{en?1:0,2}){
                    Models.check();
                    if(missing(app,i))fetch(app.getNoBackupFilesDir(),i);
                }
                Models.notice="模型已就绪，可离线生成字幕。";
            }catch(Exception e){
                Models.notice=Thread.currentThread().isInterrupted()||e instanceof InterruptedException||Models.signal.isCanceled()
                    ?"已取消，已完成的模型仍可用。":"下载或校验失败，请检查网络和存储，或手动导入。";
            }finally{Models.opened=null;Models.signal=null;Models.worker=null;}
        },"model-download");
        Models.worker.start();
    }
    static void fetch(File dir,int i)throws Exception{
        URL url=new URL(base+names[i]);
        Models.status="正在连接 · "+names[i];
        for(int hop=0;hop<5;hop++){
            Models.check();
            String h=url.getHost();
            if(!"https".equals(url.getProtocol())||!(h.equals("github.com")||h.endsWith(".githubusercontent.com")))throw new IOException();
            HttpsURLConnection http=(HttpsURLConnection)url.openConnection();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(20000);http.setReadTimeout(45000);
            http.setRequestProperty("Accept-Encoding","identity");
            http.setUseCaches(false);
            try{
                int code=http.getResponseCode();
                if(code>=300&&code<400){url=new URL(url,http.getHeaderField("Location"));continue;}
                if(code!=200||http.getContentLengthLong()>sizes[i])throw new IOException();
                // HaasFiles bounds each extracted file and verifies its pinned SHA-256 before atomic install.
                try(InputStream in=new FilterInputStream(http.getInputStream()){
                    long received,next;
                    @Override public int read(byte[] b,int off,int len)throws IOException{
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        int n=super.read(b,off,len);
                        if(n>0){
                            received+=n;
                            if(received>sizes[i])throw new IOException();
                            if(received>=next){
                                Models.status=names[i]+" · "+(received*100/sizes[i])+"%";
                                next=received+1048576;
                            }
                        }
                        return n;
                    }
                }){
                    Models.opened=in;
                    HaasFiles.pack(i).ingest(dir,in);
                    return;
                }finally{Models.opened=null;}
            }finally{http.disconnect();}
        }
        throw new IOException();
    }
}
