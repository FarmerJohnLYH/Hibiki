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
    static volatile String summary,batchTitle;
    private static final Set<Mt> sessions=java.util.concurrent.ConcurrentHashMap.newKeySet();
    static final class Item {
        final Uri input,folder;
        final String title,output;
        volatile String status="等待中";
        int displayPercent=-1;
        volatile int result;
        volatile long sequence;
        boolean complete(){return result==1||result==2;}
        volatile boolean saving;
        volatile int language=-1,detected;
        Item language(int value){language=value;return this;}
        final Remaining eta=new Remaining();
        Item(Uri input,Uri folder,String title,boolean srt){
            this.input=input;this.folder=folder;this.title=title;
            String name=FilesIO.subtitleName(title);
            output=srt?SrtInput.output(name):name;
        }
    }
    static volatile boolean sourceOnly;
    private static final java.util.concurrent.Executor metadata=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile Context appContext;
    private static void measure(LiveQueue<Item> q,List<Item> items){
        Context context=appContext;
        if(context==null||subtitles)return;
        metadata.execute(()->{
            for(Item item:items){
                if(q!=queue||!q.accepting())return;
                if(item.eta.duration<=0&&item.result==0)item.eta.duration=FilesIO.duration(context,item.input);
            }
        });
    }
    static Remaining.Total total(LiveQueue<Item> q,long now){
        synchronized(q){
            Remaining.Total result=new Remaining.Total(q.limit());
            List<Integer> order=q.order();
            long durations=0;int known=0,samples=0;
            double cost=0;
            for(int id:order)if(!q.removed(id)){
                Remaining eta=q.get(id).eta;
                if(eta.duration>0){durations+=eta.duration;known++;}
                if(eta.cost>0){cost+=eta.cost;samples++;}
            }
            long typical=known==0?1:durations/known;
            // Reserve slots for running work before placing waiting videos in queue order.
            for(int pass=0;pass<2;pass++)for(int id:order){
                if(q.removed(id)||q.started(id)!=(pass==0))continue;
                Item item=q.get(id);
                Remaining eta=item.eta;
                long duration=eta.duration>0?eta.duration:typical;
                int pct=q.finished(id)||item.result!=0?100:eta.percent;
                long left=eta.left(now);
                double rate=eta.cost>0?eta.cost:samples==0?0:cost/samples;
                if(left==0&&known>0)left=Math.round(rate*duration*(100-pct)/100);
                result.add(duration,pct,left,q.paused(id));
            }
            return result;
        }
    }
    static volatile LiveQueue<Item> queue;
    static volatile boolean subtitles;
    private static volatile ResumeStore store;
    private final ThreadLocal<Long> waited=new ThreadLocal<>();
    private int taskId(){return slot.get()==null?-1:slot.get()-1;}
    private long elapsed(long start){return Math.max(1,SystemClock.elapsedRealtime()-start-(waited.get()==null?0:waited.get()));}
    private void boundary()throws InterruptedException{
        int id=taskId();
        if(id<0)return;
        queue.checkpoint();
        if(!queue.excess())return;
        Item item=queue.get(id);
        String before=item.status;
        item.status="已暂停 · "+before;
        item.eta.stop();
        long now=SystemClock.elapsedRealtime();
        queue.awaitTurn();
        waited.set((waited.get()==null?0:waited.get())+SystemClock.elapsedRealtime()-now);
        item.eta.start();item.status=before;
    }
    static boolean recover(Activity a){
        if(state!=IDLE||worker!=null||!ResumeStore.file(a).exists())return false;
        try{
            ResumeStore db=new ResumeStore(a);
            int flags;
            try{
                flags=db.flags();
                if(flags<0){
                    int recent=db.recent();
                    if(recent<0)return false;
                    Draft.restore(a);
                    if(state==READY)return true;
                    subtitles=(recent&4)!=0;sourceOnly=(recent&2)!=0;
                    LiveQueue<Item> saved=new LiveQueue<>(a.getSharedPreferences("audio",0).getInt("parallel",0));
                    saved.append(db.items(subtitles));db.restoreControls(saved);
                    if(saved.visible()==0)return false;
                    StringBuilder detail=new StringBuilder();
                    for(int n:saved.order())if(!saved.removed(n))
                        detail.append(saved.get(n).title).append("\n").append(saved.get(n).status).append("\n\n");
                    queue=saved;summary=detail.toString();name="已处理 "+saved.visible()+" 个文件";
                    msg="最近队列";state=SAVED;
                    return true;
                }
            }finally{db.close();}
            cancelled=false;state=RUN;msg="恢复队列";
            Intent intent=new Intent(a,Job.class).putExtra("restore",true)
                .putExtra("lanes",a.getSharedPreferences("audio",0).getInt("parallel",0))
                .putExtra("auto",(flags&1)!=0).putExtra("original",(flags&2)!=0)
                .putExtra("srt",(flags&4)!=0).putExtra(ENGLISH,(flags&8)!=0);
            if(a.startForegroundService(intent)==null)throw new IOException();
            return true;
        }catch(Exception e){fail("无法恢复队列，请重新打开应用");return false;}
    }
    private static volatile boolean standby;
    static void wake(Context c){
        LiveQueue<Item> q=queue;
        if(!standby||q==null||q.idle()||state!=RUN)return;
        standby=false;
        try{
            int flags=store.flags();
            Intent wake=new Intent(c,Job.class).putExtra("wake",true)
                .putExtra("auto",(flags&1)!=0).putExtra("original",(flags&2)!=0)
                .putExtra("srt",(flags&4)!=0).putExtra(ENGLISH,(flags&8)!=0);
            if(c.startForegroundService(wake)==null)throw new IOException();
        }catch(Exception e){standby=true;msg="继续失败，请返回前台重试";}
    }
    static boolean pendingSave(){
        LiveQueue<Item> q=queue;
        return state==RUN&&standby&&worker==null&&q!=null&&q.size()==1&&!q.removed(0)&&
                q.paused(0)&&q.get(0).status.startsWith("失败")&&!body.isEmpty();
    }
    private static void forgetDraft(Context c){
        if(!body.isEmpty()){Draft.discard(c);body="";}
    }
    static void saveCopy(Activity a,Uri target){
        if(!pendingSave())return;
        LiveQueue<Item> q=queue;
        Item it=q.get(0);
        String text=body;
        state=WRITING;
        new Thread(()->{
            try{
                FilesIO.write(a,target,text);
                synchronized(q){
                    it.status="已保存到所选位置";it.sequence=System.currentTimeMillis();it.result=1;
                    store.completed(0,it);q.pause(0,false);q.markDone(0);
                    Draft.discard(a);
                }
            }catch(Exception e){it.result=0;it.status="失败 · 请检查保存位置";}
            a.runOnUiThread(()->{state=RUN;wake(a);});
        },"subtitle-copy").start();
    }
    static int bulk(Context c,LiveQueue<Item> q,List<Integer> snapshot,boolean completed,boolean retry){
        synchronized(q){
            boolean saved=state==SAVED;
            if(queue!=q||(!saved&&(state!=RUN||cancelled||!q.accepting()))||
                    (retry&&(completed||saved)))return 0;
            List<Integer> ids=new ArrayList<>();
            for(int id:snapshot){
                Item it=q.get(id);
                if(q.removed(id)||it.saving||it.complete()!=completed)continue;
                if(retry&&(!q.paused(id)||!it.status.startsWith("失败")))continue;
                ids.add(id);
            }
            if(ids.isEmpty())return 0;
            if(saved){
                ResumeStore journal=new ResumeStore(c);
                try{
                    if(ids.size()==q.visible())journal.finish();
                    else journal.bulk(ids,false);
                }finally{journal.close();}
            }else if(store!=null)store.bulk(ids,retry);
            if(!saved&&!completed&&!retry&&ids.contains(0))forgetDraft(c);
            for(int id:ids){
                if(retry){q.get(id).status="等待重试";q.pause(id,false);}
                else q.remove(id);
            }
            if(saved){
                if(q.visible()==0)reset();
                else updateSummary(q);
            }else wake(c);
            return ids.size();
        }
    }
    private static void updateSummary(LiveQueue<Item> q){
        StringBuilder detail=new StringBuilder();
        for(int n:q.order())if(!q.removed(n))
            detail.append(q.get(n).title).append("\n").append(q.get(n).status).append("\n\n");
        summary=detail.toString();name="已处理 "+q.visible()+" 个文件";
    }
    static void control(Context c,LiveQueue<Item> q,int index,boolean remove){
        if(q==null||queue!=q)return;
        if(state==SAVED&&remove){
            if(ResumeStore.file(c).exists()){
                ResumeStore journal=new ResumeStore(c);
                try{
                    if(journal.flags()>=0||journal.recent()>=0){
                        if(q.visible()==1)journal.finish();
                        else journal.remove(index);
                    }
                }finally{journal.close();}
            }
            q.remove(index);
            if(q.visible()==0)reset();
            else updateSummary(q);
            return;
        }
        if(state!=RUN)return;
        synchronized(q){
            if(!q.accepting()||cancelled)return;
            if(index>=0&&(q.removed(index)||q.get(index).saving))return;
            if(index>=0&&!remove&&(q.finished(index)||q.get(index).result!=0))return;
            if(remove){
                if(store!=null)store.remove(index);
                if(index==0)forgetDraft(c);
                q.remove(index);
            }else{
                boolean value=index<0?!q.paused():!q.paused(index);
                if(index>=0&&!value&&q.get(index).status.startsWith("失败")){
                    if(store!=null)store.retry(index);
                    q.get(index).status="等待重试";
                }else if(store!=null)store.pause(index,value);
                if(index<0)q.pause(value);
                else q.pause(index,value);
            }
        }
        wake(c);
    }
    static boolean changeLanguage(Context c,LiveQueue<Item> q,int id,int choice){
        synchronized(q){
            Item item=q.get(id);
            if(queue!=q||state!=RUN||cancelled||!q.accepting()||q.removed(id)||item.saving||
                item.result!=0||subtitles||choice==item.language)return false;
            if(store!=null)store.changeLanguage(id,choice);
            if(id==0)forgetDraft(c);
            item.language=choice;item.detected=0;item.status="等待中";
            item.eta.reset();q.restart(id);
        }
        wake(c);
        return true;
    }
    static void move(LiveQueue<Item> q,int id,int target){
        synchronized(q){
            if(queue!=q||state!=RUN||cancelled||!q.accepting()||id==target||
                q.finished(id)||q.removed(id)||q.removed(target)||q.get(id).saving)return;
            List<Integer> ids=q.order();
            int position=ids.indexOf(target);
            ids.remove(Integer.valueOf(id));
            ids.add(position,id);
            if(store!=null)store.saveOrder(ids);
            q.reorder(ids);
        }
    }
    static int append(List<Item> more){
        LiveQueue<Item> q=queue;
        if(q==null||cancelled)return -1;
        synchronized(q){
            Set<String> keys=new HashSet<>();
            List<Item> fresh=new ArrayList<>();
            for(int k=0;k<q.size();k++)if(!q.removed(k))keys.add(key(q.get(k)));
            for(Item it:more)if(keys.add(key(it)))fresh.add(it);
            if(!q.accepting())return -1;
            if(store!=null&&!fresh.isEmpty())store.append(q.size(),fresh);
            if(!q.append(fresh))return -1;
            if(!fresh.isEmpty()&&q.size()>1&&appContext!=null)forgetDraft(appContext);
            if(store!=null)measure(q,fresh);
            return fresh.size();
        }
    }
    private static String key(Item it){
        return it.folder.getAuthority()+"|"+FilesIO.directoryId(it.folder)+"|"+it.output.toLowerCase(Locale.ROOT);
    }
    private final Map<String,Double> timing=new java.util.concurrent.ConcurrentHashMap<>();
    private String sample(String phase,boolean en){
        return phase+(en?"en":"ja")+queue.active();
    }
    private Remaining estimate(){
        Integer index=slot.get();
        return index==null?null:queue.get(index-1).eta;
    }
    private final Object externalLock=new Object(),saveLock=new Object();
    private String externalId;

    private final ThreadLocal<Integer> slot=new ThreadLocal<>();
    private static final int NOTICE=101;
    private static final String CHANNEL="subtitles";
    static final String ENGLISH="app.hibiki.EXTRA_ENGLISH";
    static final String SOURCE_NAME="app.hibiki.EXTRA_SOURCE_NAME", DURATION="app.hibiki.EXTRA_DURATION";
    private boolean english,original,srtInput,automatic;
    private Uri singleFolder;
    private long lastNotify;
    private volatile boolean timedOut;
    private PowerManager.WakeLock lock;
    static void reset(){
        if(worker==null&&store!=null){store.close();store=null;}
        standby=false;queue=null;summary=batchTitle=null;state=IDLE;body=msg=name="";file=null;progress=-1;
    }
    static void cancel(){
        if(state!=RUN)return;
        cancelled=true;
        for(Mt mt:sessions)mt.cancel();
        LiveQueue<Item> q=queue;
        if(q!=null)q.stop();
        Thread w=worker;
        if(w!=null)w.interrupt();
    }
    @Override public IBinder onBind(Intent i){return null;}
    private Notification notice(String label){
        Intent view=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notify)
            .setVisibility(Notification.VISIBILITY_SECRET).setContentTitle(getString(R.string.app_name)).setContentText(label).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this,0,view,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
            .setProgress(100,Math.max(0,progress),progress<0).build();
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(!Privacy.accepted(this)){stopSelf(id);return START_NOT_STICKY;}
        if(worker!=null)return START_NOT_STICKY;
        if(i==null||i.getData()==null&&!i.getBooleanExtra("restore",false)&&!i.getBooleanExtra("wake",false)){stopSelf();return START_NOT_STICKY;}
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"字幕生成",NotificationManager.IMPORTANCE_LOW));
            Notification n=notice("准备音轨");
            if(Build.VERSION.SDK_INT>=35)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
            else if(Build.VERSION.SDK_INT>=29)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTICE,n);
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Hibiki:Process");
            lock.acquire(6*3600000L);
            externalId=null;
            automatic=i.getBooleanExtra("auto",false);
            original=i.getBooleanExtra("original",false);srtInput=i.getBooleanExtra("srt",false);
            english=i.getBooleanExtra(ENGLISH,false);
            final Uri u=i.getData();
            String display=i.getStringExtra(SOURCE_NAME);
            long duration=i.getLongExtra(DURATION,-1);
            ArrayList<Uri> folders=i.getParcelableArrayListExtra("folders");
            singleFolder=i.getParcelableExtra("singleFolder");
            subtitles=srtInput;sourceOnly=original;appContext=getApplicationContext();
            if(i.getBooleanExtra("wake",false)){
                if(queue==null||store==null)throw new IOException();
                worker=new Thread(this::batch,"subtitle-continue");
            }else if(i.getBooleanExtra("restore",false)){
                store=new ResumeStore(this);
                queue=new LiveQueue<>(i.getIntExtra("lanes",0));
                List<Item> items=store.items(srtInput);
                if(items.isEmpty())throw new IOException();
                queue.append(items);store.restoreControls(queue);file=items.get(0).input;
                if(items.size()==1&&queue.paused(0)&&items.get(0).status.startsWith("失败")&&Draft.load(this)&&!items.get(0).output.equals(name))forgetDraft(this);
                worker=new Thread(this::batch,"subtitle-resume");
            }else if(folders==null)worker=new Thread(()->runJob(u,display,duration),"subtitle-worker");
            else{
                queue=new LiveQueue<>(i.getIntExtra("lanes",0));
                ArrayList<String> names=i.getStringArrayListExtra("titles");
                List<Item> items=new ArrayList<>();
                for(int k=0;k<folders.size();k++){
                    Uri source=i.getClipData().getItemAt(k).getUri();
                    items.add(new Item(source,folders.get(k),names.get(k),srtInput).language(automatic?0:english?2:1));
                }
                append(items);
                store=new ResumeStore(this);
                store.begin((automatic?1:0)|(original?2:0)|(srtInput?4:0)|(english?8:0),queue.snapshot());
                worker=new Thread(this::batch,"subtitle-queue");
            }
            if(queue!=null&&!i.getBooleanExtra("wake",false))measure(queue,queue.snapshot());
            worker.start();
        }catch(Throwable e){if(store!=null){store.close();store=null;}worker=null;fail("无法启动后台处理，请回到应用重试。");stopSelf();}
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int id,int type){
        timedOut=true;cancel();stopSelf();
    }
    @Override public void onDestroy(){
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
    private synchronized void report(String s,int n)throws InterruptedException{
        check();
        if(slot.get()!=null){
            LiveQueue<Item> q=queue;
            q.get(slot.get()-1).status=s;
            s="第 "+q.ordinal(slot.get()-1)+" 个 · "+s;
            Remaining eta=q.get(slot.get()-1).eta;
            if(n>=0)eta.percent=Math.max(eta.percent,srtInput?Math.max(0,(n-55)*99/44):n);
            n=eta.percent;
            if(q.visible()>1&&SystemClock.elapsedRealtime()-lastNotify>3000)n=total(q,SystemClock.elapsedRealtime()).percent();
        }
        msg=s;progress=n;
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
    private List<Cue> recognize(Uri u,long duration,boolean english)throws Exception{
        int id=taskId();
        ResumeStore.Point point=id>=0?store.point(id):new ResumeStore.Point();
        final List<Cue> all=id>=0?store.cues(id,0):new ArrayList<>();
        if(point.complete)return english?all:Phrases.join(all);
        if(id>=0)store.units(id,duration,0,0);
        waited.set(0L);
        long began=SystemClock.elapsedRealtime();
        long offset=point.samples;
        if(offset>0)report("继续识别 · "+clock(offset/16),duration<=0?-1:(int)Math.min(54,55*(offset/16)/duration));
        class Chunks implements AudioDecoder.Sink {
                Asr asr;
                EnglishAsr en;
                final String language=english?"英语":"日语";
                final float[] buf=new float[120*16000];
                int used;long total=offset;
                public void write(float[] data,int n)throws Exception{
                    check();boundary();int at=0;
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
                    float[] input=Arrays.copyOf(buf,n);
                    HaasAsr.Progress step=samples->{
                        boundary();
                        long position=(total+Math.min(samples,n))/16;
                        long now=SystemClock.elapsedRealtime(),elapsed=elapsed(began);
                        Remaining eta=estimate();
                        if(eta!=null){
                            Double mt=timing.get(sample("mt",english));
                            double rate=elapsed/(double)Math.max(1,position-offset/16);
                            double translation=original?0:mt==null?rate*43/55:mt;
                            eta.cost=rate+translation;
                            long tail=1000+Math.round(translation*duration);
                            eta.update(now,elapsed,position-offset/16,duration-offset/16,tail);
                        }
                        int weight=original?99:55;
                        report("识别"+language+" · "+clock(position)+(duration>0?" / "+clock(duration):""),duration>0?(int)Math.min(weight,weight*position/duration):-1);
                    };
                    step.window(0);
                    List<Cue> part=english?en.recognize(input,total/16,step):asr.recognize(input,total/16,step);
                    if(id>=0)store.segment(id,total+n,all.size(),part,false);
                    all.addAll(part);
                    total+=n;
                    used-=n;System.arraycopy(buf,n,buf,0,used);
                }
            }
        Chunks stream=new Chunks();
        try{
            AudioDecoder.decode(this,u,stream,english,offset);
            stream.process(stream.used);
            if(id>=0)store.segment(id,stream.total,all.size(),Collections.emptyList(),true);
        }finally{
            if(stream.asr!=null)stream.asr.close();
            if(stream.en!=null)stream.en.close();
        }
        return english?all:Phrases.join(all);
    }
    private List<Cue> translate(List<Cue> jp,boolean external,boolean english)throws Exception{
            File weights=Models.current(this);
            Remaining eta=estimate();
            if(eta!=null)eta.start();
            int id=taskId(),kind=external?2:1;
            List<Cue> zh=id<0?new ArrayList<>():store.cues(id,kind);
            int resumed=zh.size();
            if(id>=0)store.units(id,eta.duration,kind,jp.size());
            if(resumed==jp.size())return zh;
            report(resumed>0?"继续翻译 · "+resumed+" / "+jp.size():"正在加载翻译模型",55+43*resumed/jp.size());
            if(resumed>jp.size())throw new IOException("字幕与断点不匹配");
            Mt session=null;
            try(Mt t=external?RemoteMt.load(this,weights,Gguf.inspect(weights)):FilesIO.translator(this,queue==null?1:queue.limit())){
                session=t;sessions.add(t);
                // Within one video only. Never persist the dialogue cache.
                Map<String,String> cache=new LinkedHashMap<String,String>(300,.75f,true){
                    protected boolean removeEldestEntry(Map.Entry<String,String> entry){return size()>256;}
                };
                long began=SystemClock.elapsedRealtime();
                waited.set(0L);
                int done=resumed;
                long characters=0,translated=0;
                for(int k=resumed;k<jp.size();k++)characters+=jp.get(k).text.length();
                long span=jp.get(jp.size()-1).endMs-jp.get(0).startMs;
                for(Cue a:jp.subList(resumed,jp.size())){
                    if(id>=0)queue.checkpoint();
                    if(external&&id>=0&&queue.excess())throw new YieldModel();
                    if(!external)boundary();
                    report("翻译成中文  ·  "+(done+1)+" / "+jp.size(),55+43*done/jp.size());
                    check();
                    String source=english?a.text:Phrases.forTranslation(a.text);
                    String s=cache.get(source);
                    if(s==null){
                        if(!external && t instanceof NativeMt)MtLookahead.prepare((NativeMt)t,jp,done,english,cache);
                        s=english?t.translateEnglish(source):t.translate(source);
                        cache.put(source,s);
                    }
                    check();
                    if(s==null || s.trim().isEmpty() || (external && (s.contains("[日] ")||s.contains("[英] "))))throw new IOException("有对白未能翻译，请重新生成。");
                    Cue translatedCue=new Cue(a.startMs,a.endMs,s);
                    if(id>=0)store.cue(id,kind,done,translatedCue);
                    zh.add(translatedCue);done++;
                    translated+=a.text.length();
                    if(eta!=null&&done-resumed>=2){
                        long now=SystemClock.elapsedRealtime();
                        eta.update(now,elapsed(began),translated,characters,1000);
                        if(eta.duration>0&&translated>0&&resumed==0)
                            eta.cost=elapsed(began)*(double)characters/translated/eta.duration*(srtInput?1:98.0/43);
                        if(resumed==0&&done==jp.size()&&span>=30000&&done>=8)
                            timing.put(sample("mt",english),(now-began)/(double)span);
                    }
                }
            }finally{if(session!=null)sessions.remove(session);}
            return zh;
    }
    private static final class Result {
        final String text,note;
        Result(String text,String note){this.text=text;this.note=note;}
    }
    private static final class YieldModel extends Exception {}
    private String stamp(Uri uri)throws IOException{
        try(android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"r")){
            android.system.StructStat stat=android.system.Os.fstat(fd.getFileDescriptor());
            return stat.st_size+":"+stat.st_mtime;
        }catch(Exception e){throw new IOException("读取失败，请检查源目录授权",e);}
    }
    private final java.util.concurrent.atomic.AtomicBoolean verifying=new java.util.concurrent.atomic.AtomicBoolean();
    private Result generate(Uri u,long duration)throws Exception{
            int id=taskId();
            ResumeStore.Point saved=id<0?new ResumeStore.Point():store.point(id);
            String identity=id<0?"":stamp(u);
            if(saved.stamp!=null&&!saved.stamp.equals(identity))throw new IOException("源文件已变化，无法沿用断点");
            int choice=id<0?-1:queue.get(id).language;
            if(choice<0)choice=automatic?0:this.english?2:1;
            boolean english=saved.english!=null?saved.english:choice==0?AutoLanguage.english(this,u,this.english):choice==2;
            if(id>=0)synchronized(queue){queue.checkpoint();queue.get(id).detected=english?2:1;}
            if(id>=0&&saved.stamp==null)store.identify(id,english,identity);

            if(!srtInput&&duration<=0)duration=FilesIO.duration(this,u);
            if(id>=0&&duration>0)estimate().duration=duration;
            report(srtInput?"正在读取字幕":"正在读取音轨",-1);
            if(!original&&!srtInput&&!saved.complete&&!Models.active(this)&&verifying.compareAndSet(false,true)){
                java.io.File root=getNoBackupFilesDir();
                if(root!=null)metadata.execute(()->HaasFiles.preverifyTranslation(root));
            }
            List<Cue> jp=srtInput?SrtInput.read(getContentResolver().openInputStream(u)):recognize(u,duration,english);
            check();
            if(jp.isEmpty())throw new IOException("没有识别到对白，请检查所选语言和音轨。");
            if(id>=0&&srtInput)estimate().duration=Math.max(1,jp.get(jp.size()-1).endMs);
            List<Cue> zh;
            boolean fallback=false;
            if(estimate()!=null)estimate().start();
            if(original)zh=jp;
            else if(Models.active(this)){
                report("等待自带翻译模型",55);
                try{while(true){
                    boundary();
                    try{synchronized(externalLock){
                    check();if(id>=0)queue.checkpoint();
                    if(externalId==null)externalId=Origins.external(this);
                    zh=translate(jp,true,english);
                    break;
                    }}catch(YieldModel retry){boundary();}
                }}
                catch(InterruptedException stopped){throw stopped;}
                catch(Exception|LinkageError e){
                    check();
                    if(!HaasFiles.pack(2).ready(this))throw new IOException("自带模型不可用，请导入 Hy-MT3 后重试。");
                    fallback=true;
                    report("导入的模型不可用，正在用Hy-MT3重译",55);
                    zh=translate(jp,false,english);
                }
            }else zh=translate(jp,false,english);
            report("整理时间轴",99);
            String text=srtInput?Subtitles.cleanSrt(SrtInput.write(zh)):Subtitles.export(zh);
            if(text.trim().isEmpty())throw new IOException("没有生成有效字幕。");
            check();
            String finalMsg=choice==0?(english?"英语 · ":"日语 · "):"";
            int unresolved=0;
            String marker=english?"[英]":"[日]";
            for(Cue c:zh)if(c.text.contains(marker+" "))unresolved++;
            if(unresolved!=0)finalMsg=unresolved+" 条字幕含未译原文，已标记 "+marker.charAt(1)+"。"+finalMsg;
            if(fallback)finalMsg="本次已改用内置模型。"+finalMsg;
            Origins.record(this,text,(english?"英语 · ":"日语 · ")+(original?"原文":Models.active(this)&&!fallback?externalId:"默认 Hy-MT3"));
            return new Result(text,finalMsg);
    }

    static Uri readable(Context context,Item item)throws IOException{
        try(android.os.ParcelFileDescriptor test=context.getContentResolver().openFileDescriptor(item.input,"r")){
            if(test!=null)return item.input;
        }catch(Exception ignored){}
        String root=FilesIO.directoryId(item.folder);
        Uri children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(item.folder,root);
        String[] cols={"_display_name","document_id"};
        try(android.database.Cursor c=context.getContentResolver().query(children,cols,null,null,null)){
            while(c!=null&&c.moveToNext())if(item.title.equals(c.getString(0)))
                return android.provider.DocumentsContract.buildDocumentUriUsingTree(item.folder,c.getString(1));
        }
        throw new IOException("请检查视频及源目录授权");
    }
    private void process(Item item,int index){
        if(item.result!=0)return;
        slot.set(index+1);
        item.status="检查同名字幕";item.eta.start();
        try{
            check();
            synchronized(queue){queue.checkpoint();store.prepareLanguage(index);}
            String existing=Origins.existing(this,item.folder,item.output);
            if(existing!=null)synchronized(queue){queue.checkpoint();item.status="已存在 · "+existing;item.result=2;return;}
            boundary();
            Result result=generate(readable(this,item),item.eta.duration);
            synchronized(saveLock){
                check();
                synchronized(queue){queue.checkpoint();item.saving=true;}
                item.status="正在保存";
                if(queue.size()==1){body=result.text;name=item.output;Draft.keep(this,name,body);}
                FilesIO.saveIn(this,item.folder,item.output,result.text);
                if(!body.isEmpty())Draft.discard(this);
            }
            item.status=result.note+"已保存到源目录";item.result=1;
        }catch(FilesIO.Exists e){item.status="已有字幕，未覆盖";item.result=2;}
        catch(LiveQueue.Suspend e){
            item.status="等待继续";
            if(!queue.removed(index))try{item.status=store.position(index);}
            catch(RuntimeException ignored){}
        }
        catch(InterruptedException e){item.status="已取消";}
        catch(OutOfMemoryError e){item.status="失败 · 内存不足，请减少并行数";}
        catch(Exception|LinkageError e){
            String reason=e.getMessage();
            item.status=reason!=null&&reason.matches(".*[一-龥].*")?"失败 · "+reason:"失败 · 请检查文件及目录权限";
        }finally{
            item.eta.stop();slot.remove();waited.remove();
            synchronized(queue){
                if(item.complete()){
                    long seq=System.currentTimeMillis();
                    for(Item previous:queue.snapshot())seq=Math.max(seq,previous.sequence+1);
                    item.sequence=seq;
                }
                item.saving=false;
                if(item.status.startsWith("失败")&&!queue.removed(index)&&!cancelled){
                    try{store.failed(index,item.status);}
                    catch(RuntimeException error){item.status="失败 · 无法记录状态，请检查存储空间";}
                    queue.pause(index,true);
                    queue.restart(index);
                }
            }
            if(queue.removed(index)||item.result!=0)try{
                if(queue.removed(index))store.remove(index);
                else store.completed(index,item);
            }
            catch(RuntimeException error){android.util.Log.w("Hibiki","Cannot journal output status");}
        }
    }
    private void batch(){
        LiveQueue<Item> q=queue;
        q.run(new LoadBudget(this,!original),this::process);
        if(q.accepting()){
            // Paused work has released its models. A visible activity can restart the service.
            new Handler(Looper.getMainLooper()).post(()->{
                worker=null;standby=true;msg="已暂停";
                if(lock!=null&&lock.isHeld())lock.release();
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
                wake(this);
            });
            return;
        }
        int saved=0,skipped=0;
        StringBuilder details=new StringBuilder();
        for(int index:q.order()){
            if(q.removed(index))continue;
            Item item=q.get(index);
            if(item.result==1)saved++;
            if(item.result==2)skipped++;
            if(item.status.equals("等待中"))item.status="未处理";
            details.append(item.title).append("\n").append(item.status).append("\n\n");
        }
        int finish=SAVED;
        if(q.visible()==0){
            finish=IDLE;body=name=msg="";summary=null;
        }else if(q.size()==1){
            Item item=q.get(0);name=item.output;msg=item.status;
            if(item.result==2){summary=details.toString();msg="同名字幕已存在，未覆盖";}
            else if(item.result==0)finish=!body.isEmpty()?READY:cancelled?IDLE:ERROR;
        }else{
            summary=details.toString();body="";
            name="保存 "+saved+" · 跳过 "+skipped+" · 未完成 "+(q.visible()-saved-skipped);
            msg=timedOut?"系统限时":cancelled?"队列已停止":"处理结束";
        }
        try{
            if(q.visible()==0||finish==READY)store.finish();
            else if(saved+skipped==q.visible())store.archive();
        }catch(RuntimeException error){msg="无法更新队列记录";}
        finally{store.close();store=null;}
        final int target=finish;
        new Handler(Looper.getMainLooper()).post(()->{
            worker=null;progress=-1;state=target;if(target==IDLE)reset();
            stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
        });
    }
    private void runJob(Uri u,String display,long duration){
        int finish=ERROR;
        String finalMsg="";
        try{
            check();file=u;name=display==null?FilesIO.name(this,u):FilesIO.subtitleName(display);
            if(srtInput)name=SrtInput.output(name);
            Uri known=singleFolder!=null?singleFolder:FilesIO.authorized(this,u);
            if(known==null)throw new IOException("请重新授权源目录");
            if(known!=null){
                try{
                    String found=Origins.existing(this,known,name);
                    if(found!=null){
                        finish=SAVED;summary=name+"\n"+found;finalMsg="同名字幕已存在，未覆盖";return;
                    }
                }catch(Exception ignored){check();}
            }
            Result result=generate(u,duration);
            String text=result.text;
            check();body=text;
            Draft.keep(this,name,text);
            finish=READY;finalMsg="请选择字幕保存位置";
            try{
                Uri tree=known;
                if(tree!=null){
                    FilesIO.saveIn(this,tree,name,text);
                    Draft.discard(this);
                    finish=SAVED;finalMsg="已保存到源目录";
                }
            }catch(FilesIO.Exists e){finalMsg="已有同名字幕，请另存一份。";}
            catch(Exception e){finalMsg="请重新选择可写的保存位置。";}
            finalMsg=result.note+finalMsg;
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
