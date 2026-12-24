package app.hibiki;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import java.util.*;
import java.io.*;

public final class Job extends Service {
    static final int IDLE=0,RUN=1,READY=2,SAVED=3,ERROR=4,WRITING=5;
    static volatile int state;
    static volatile String name="",body="",msg="";
    static volatile int progress=-1;
    static volatile Uri file;
    static volatile boolean cancelled;
    static volatile Thread worker;
    private static volatile Mt activeMt;
    private static final int NOTICE=101;
    private static final String CHANNEL="subtitles";
    static final String ENGLISH="app.hibiki.EXTRA_ENGLISH";
    static final String SOURCE_NAME="app.hibiki.EXTRA_SOURCE_NAME", DURATION="app.hibiki.EXTRA_DURATION";
    private boolean english;
    private long lastNotify;
    private volatile boolean timedOut;
    private PowerManager.WakeLock lock;
    static void reset(){
        state=IDLE;body=msg=name="";file=null;progress=-1;
    }
    static void cancel(){
        if(state!=RUN)return;
        cancelled=true;
        Mt mt=activeMt;
        if(mt!=null)mt.cancel();
        Thread w=worker;
        if(w!=null)w.interrupt();
    }
    @Override public IBinder onBind(Intent i){return null;}
    private Notification notice(String label){
        Intent view=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notify)
            .setContentTitle(getString(R.string.app_name)).setContentText(label).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this,0,view,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
            .setProgress(100,Math.max(0,progress),progress<0).build();
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(worker!=null)return START_NOT_STICKY;
        if(i==null||i.getData()==null){stopSelf();return START_NOT_STICKY;}
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"字幕生成",NotificationManager.IMPORTANCE_LOW));
            Notification n=notice("准备音轨");
            if(Build.VERSION.SDK_INT>=35)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
            else if(Build.VERSION.SDK_INT>=29)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTICE,n);
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Hibiki:Process");
            lock.acquire(6*3600000L);
            english=i.getBooleanExtra(ENGLISH,false);
            final Uri u=i.getData();
            String display=i.getStringExtra(SOURCE_NAME);
            long duration=i.getLongExtra(DURATION,-1);
            worker=new Thread(()->runJob(u,display,duration),"subtitle-worker");
            worker.start();
        }catch(Throwable e){worker=null;fail("无法启动后台处理，请回到应用重试。");stopSelf();}
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int id,int type){
        timedOut=true;cancel();stopSelf();
    }
    @Override public void onDestroy(){
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
    private void report(String s,int n)throws InterruptedException{
        check();msg=s;progress=n;
        long t=SystemClock.elapsedRealtime();
        if(t-lastNotify>3000){
            lastNotify=t;
            try{getSystemService(NotificationManager.class).notify(NOTICE,notice(s));}catch(Exception ignored){}
        }
    }
    private static void check()throws InterruptedException{
        if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
    private static void fail(String s){msg=s;state=ERROR;}
    static String clock(long ms){
        long t=Math.max(ms,0)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",t/60,t%60);
    }
    private List<Cue> recognize(Uri u,long duration)throws Exception{
        final ArrayList<Cue> all=new ArrayList<>();
        class Chunks implements AudioDecoder.Sink {
                Asr asr;
                EnglishAsr en;
                final String language=english?"英语":"日语";
                final float[] buf=new float[120*16000];
                int used;long total;
                public void write(float[] data,int n)throws Exception{
                    check();int at=0;
                    while(at<n){
                        int copy=Math.min(buf.length-used,n-at);
                        System.arraycopy(data,at,buf,used,copy);
                        at+=copy;used+=copy;
                        if(used==buf.length){
                            int end=used;double lowest=Double.MAX_VALUE;
                            for(int start=used-64000;start+1600<=used;start+=1600){
                                double power=0;
                                for(int j=start;j<start+1600;j++)power+=buf[j]*buf[j];
                                if(power<lowest){lowest=power;end=start+800;}
                            }
                            process(end);
                        }
                    }
                }
                void process(int n)throws Exception{
                    if(n<=0)return;
                    if(asr==null&&en==null){
                        report("正在准备离线"+language+"模型",0);
                        if(english)en=new EnglishAsr(HaasFiles.english(Job.this));
                        else asr=new Asr(Job.this);
                    }
                    report("识别"+language+"  ·  "+clock(total/16)+(duration>0?" / "+clock(duration):""),duration>0?(int)Math.min(54,55*(total/16)/duration):-1);
                    float[] input=Arrays.copyOf(buf,n);
                    all.addAll(english?en.recognize(input,total/16):asr.recognize(input,total/16));
                    total+=n;used-=n;System.arraycopy(buf,n,buf,0,used);
                }
            }
        Chunks stream=new Chunks();
        try{
            AudioDecoder.decode(this,u,stream,english);
            stream.process(stream.used);
        }finally{
            if(stream.asr!=null)stream.asr.close();
            if(stream.en!=null)stream.en.close();
        }
        return english?all:Phrases.join(all);
    }
    private List<Cue> translate(List<Cue> jp,boolean external)throws Exception{
            File weights=Models.current(this);
            report("正在加载翻译模型",55);
            List<Cue> zh=new ArrayList<>();
            try(Mt t=external?RemoteMt.load(this,weights,Gguf.inspect(weights)):FilesIO.translator(this)){
                activeMt=t;
                // Within one video only. Never persist the dialogue cache.
                Map<String,String> cache=new LinkedHashMap<String,String>(300,.75f,true){
                    protected boolean removeEldestEntry(Map.Entry<String,String> entry){return size()>256;}
                };
                int done=0;
                for(Cue a:jp){
                    report("翻译成中文  ·  "+(done+1)+" / "+jp.size(),55+43*done/jp.size());
                    check();
                    String source=english?a.text:Phrases.forTranslation(a.text);
                    String s=cache.get(source);
                    if(s==null){s=english?t.translateEnglish(source):t.translate(source);cache.put(source,s);}
                    check();
                    if(s==null || s.trim().isEmpty() || (external && (s.contains("[日] ")||s.contains("[英] "))))throw new IOException("有对白未能翻译，请重新生成。");
                    zh.add(new Cue(a.startMs,a.endMs,s));done++;
                }
            }finally{activeMt=null;}
            return zh;
    }
    private void runJob(Uri u,String display,long duration){
        int finish=ERROR;
        String finalMsg="";
        try{
            check();file=u;name=display==null?FilesIO.name(this,u):FilesIO.subtitleName(display);
            if(duration<=0)duration=FilesIO.duration(this,u);
            report("正在读取音轨",-1);
            List<Cue> jp=recognize(u,duration);
            check();
            if(jp.isEmpty())throw new IOException("没有识别到对白，请检查所选语言和音轨。");
            List<Cue> zh;
            boolean fallback=false;
            if(Models.active(this)){
                try{zh=translate(jp,true);}
                catch(Exception|LinkageError e){
                    check();
                    if(!HaasFiles.pack(2).ready(this))throw new IOException("自带模型不可用，请导入 Hy-MT3 后重试。");
                    fallback=true;
                    report("导入的模型不可用，正在用Hy-MT3重译",55);
                    zh=translate(jp,false);
                }
            }else zh=translate(jp,false);
            report("整理时间轴",99);
            String text=Subtitles.srt(zh);
            if(text.trim().isEmpty())throw new IOException("没有生成有效字幕。");
            check();body=text;
            Draft.keep(this,name,text);
            finish=READY;finalMsg="请选择字幕保存位置";
            try{
                Uri tree=FilesIO.authorized(this,u);
                if(tree!=null){
                    FilesIO.saveIn(this,tree,name,text);
                    Draft.discard(this);
                    finish=SAVED;finalMsg="已保存到视频所在文件夹";
                }
            }catch(FilesIO.Exists e){finalMsg="已有同名字幕，请另存一份。";}
            catch(Exception e){finalMsg="请重新选择可写的保存位置。";}
            int unresolved=0;
            String marker=english?"[英]":"[日]";
            for(Cue c:zh)if(c.text.contains(marker+" "))unresolved++;
            if(unresolved!=0)finalMsg=unresolved+" 条字幕含未译原文，已标记 "+marker+"。"+finalMsg;
            if(fallback)finalMsg="本次已改用内置模型。"+finalMsg;
        }catch(Throwable e){
            if(timedOut){finish=ERROR;finalMsg="系统已限制后台处理时间，请稍后重试。";}
            else if(cancelled||e instanceof InterruptedException){finish=IDLE;finalMsg="已取消";}
            else if(e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches(".*[一-龥].*"))finalMsg=e.getMessage();
            else if(e instanceof OutOfMemoryError)finalMsg="可用内存不足，请关闭其他应用后重试。";
            else if(e instanceof SecurityException)finalMsg="文件访问权限已失效，请重新选择视频。";
            else if(e instanceof IllegalStateException&&e.getMessage()!=null&&e.getMessage().startsWith("MT "))
                finalMsg="翻译模型运行失败，请关闭其他应用并重试。";
            else if(e instanceof UnsatisfiedLinkError)finalMsg="本机无法加载离线引擎，请核对处理器架构。";
            else finalMsg="处理失败，请确认视频可以正常播放，或换一个文件重试。";
        }finally{
            final int target=finish;final String status=finalMsg;
            new Handler(Looper.getMainLooper()).post(()->{
                worker=null;
                if(target==IDLE)reset();
                msg=status;state=target;progress=-1;
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
            });
        }
    }
}
