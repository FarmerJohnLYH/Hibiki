package app.hibiki;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static final int OPEN=1,TREE=2,SAVE=3,MODEL=4;
    static final int INK=0xff152f29,MUTED=0xff526860,GREEN=0xff006957;
    final Handler main=new Handler(Looper.getMainLooper());
    TextView title,description,hint;
    Button primary,secondary,model;
    ProgressBar bar;
    int last=-1;
    private ScrollView scroll;
    private LinearLayout outer;
    ConfirmationView review;
    Uri selected;
    static final int OUTPUT=8,ADD=9,GRANT=10,AUTHORIZE=12,MORE=13;
    QueuePanel queuePanel;
    boolean appending;
    private java.util.ArrayList<String> titles;
    private boolean blocked(){return busy()&&!(appending&&Job.state==Job.RUN);}
    private int preferred(){return getSharedPreferences(PREFS,0).getInt("parallel",0);}
    private java.util.ArrayList<Uri> targets;
    private String[] parents;
    private boolean planning,resumePlan;
    private void plan(){plan(-1);}
    private void plan(int justGranted){
        if(planning)return;
        planning=true;
        int token=revision;
        java.util.ArrayList<Uri> inputs=batch==null?new java.util.ArrayList<>(java.util.Collections.singletonList(selected)):new java.util.ArrayList<>(batch);
        Context app=getApplicationContext();
        metadata.execute(()->{
            java.util.ArrayList<String> names=new java.util.ArrayList<>();
            String[] ids=new String[inputs.size()];
            java.util.ArrayList<Uri> result=new java.util.ArrayList<>();
            for(int n=0;n<inputs.size();n++){
                Uri item=inputs.get(n);
                String filename=FilesIO.displayName(app,item);
                if(filename.isEmpty()&&FilesIO.STORAGE.equals(item.getAuthority())){
                    try{
                        String id=DocumentsContract.getDocumentId(item);
                        filename=id.substring(id.lastIndexOf('/')+1);
                    }catch(Exception ignored){}
                }
                if(filename.isEmpty())filename="视频-"+Integer.toHexString(item.toString().hashCode());
                names.add(filename);
                ids[n]=FilesIO.sourceDirectory(app,item);
                Uri output=null;
                try{output=FilesIO.authorized(app,item,ids[n]);}catch(Exception ignored){}
                // Prefer the durable tree grant. Per-file grants can evict older folder grants.
                result.add(output);
            }
            main.post(()->{
                if(token!=revision||selected==null)return;
                planning=false;
                if(!started){resumePlan=true;return;}
                if(blocked()){if(appending)clearSelection();return;}
                titles=names;parents=ids;targets=result;
                if(justGranted>=0&&result.get(justGranted)==null){
                    if(appending)clearSelection();
                    say("未能确认源目录，请选择视频所在文件夹并允许读写");
                    return;
                }
                advance();
            });
        });
    }
    private void advance(){
        if(targets==null||selected==null||blocked()||Job.state==Job.READY)return;
        int n=targets.indexOf(null);
        if(n<0){launch();return;}
        say(parents[n]==null?"请授权所选文件所在的文件夹":"请授权 "+parents[n]+" 或其上级目录");
        pick(GRANT);
    }
    private void granted(Uri tree){
        if(targets==null||parents==null||selected==null||blocked()||Job.state==Job.READY)return;
        int n=targets.indexOf(null);
        if(n<0)return;
        if(parents[n]!=null&&FilesIO.under(tree,parents[n])==null){
            if(appending)clearSelection();
            say("所选目录不包含视频，请重新选择源目录");
            return;
        }
        FilesIO.remember(this,tree);
        plan(n);
    }
    java.util.ArrayList<Uri> batch;
    int lanes;
    void chooseLanes(){
        LiveQueue<Job.Item> q=Job.state==Job.RUN?Job.queue:null;
        if(q==null&&busy())return;
        if(q==null&&batch==null){if(display!=null)pick(OUTPUT);return;}
        String[] choices={"智能","1 个 · 逐个处理","2 个","3 个","4 个"};
        new AlertDialog.Builder(this).setTitle("最大并行数")
            .setSingleChoiceItems(choices,q==null?lanes:q.mode(),(d,i)->{
                d.dismiss();lanes=i;
                getSharedPreferences(PREFS,0).edit().putInt("parallel",i).apply();
                if(q!=null)q.setMode(i);
                refresh();
            }).show();
    }
    private String display;
    private long duration;
    private int revision;
    private Future<?> lookup;
    private Runnable timeout;
    private static final ExecutorService metadata=Executors.newFixedThreadPool(2);
    boolean started,english;
    private static final String PREFS="audio",ENGLISH="english";
    int mode;
    boolean hasTranslation(){return !ModelDownload.missing(this,2);}
    boolean original(){return mode==1||(mode==0&&!hasTranslation());}
    int needed(){
        if(mode==0&&defaultLanguage()!=0)return ModelDownload.missing(this,defaultLanguage()-1)?defaultLanguage()-1:-1;
        if(mode!=2&&ModelDownload.missing(this,english?1:0)&&(mode!=0||ModelDownload.missing(this,english?0:1)))return english?1:0;
        return mode>=2&&!hasTranslation()?2:-1;
    }
    void notifications(){
        if(!Privacy.accepted(this))return;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0
                &&!getSharedPreferences(PREFS,0).getBoolean("asked",false)){
            getSharedPreferences(PREFS,0).edit().putBoolean("asked",true).apply();
            new AlertDialog.Builder(this).setTitle("显示后台进度")
                .setMessage("通知用于显示下载和字幕制作进度。不开启也能继续处理。")
                .setNegativeButton("暂不开启",null).setPositiveButton("继续",(d,w)->
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},98)).show();
        }
    }
    static final String[] LANGUAGES={"智能识别","日语","英语"};
    int defaultLanguage(){return getSharedPreferences(PREFS,0).getInt("videoLanguage",0);}
    void defaultDialog(){
        new AlertDialog.Builder(this).setTitle("默认语言 · 仅用于新视频")
            .setSingleChoiceItems(LANGUAGES,defaultLanguage(),(d,i)->{
                d.dismiss();
                getSharedPreferences(PREFS,0).edit().putInt("videoLanguage",i).apply();
                if(mode!=2){mode=0;english=i==2;
                    getSharedPreferences(PREFS,0).edit().putInt("mode",0).putBoolean(ENGLISH,english).apply();}
                last=-1;refresh();
            }).setNegativeButton("取消",null).show();
    }
    void chooseLanguage(){
        if(busy()||Job.state==Job.READY)return;
        String[] choices={"默认 · "+LANGUAGES[defaultLanguage()],"日语视频 → 日语原文","英语视频 → 英语原文","日语视频 → 中文字幕","英语视频 → 中文字幕","日语 SRT → 中文","英语 SRT → 中文"};
        new AlertDialog.Builder(this).setTitle("选择任务")
            .setSingleChoiceItems(choices,mode==0?0:(mode==2?5:original()?1:3)+(english?1:0),(dialog,which)->{
                dialog.dismiss();
                if(busy()||Job.state==Job.READY)return;
                which--;
                int next=which<0?0:which<2?1:which<4?3:2;
                if((next==2)!=(mode==2))clearSelection();
                mode=next;
                english=mode==0?defaultLanguage()==2:which%2==1;
                getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(ENGLISH,english).putInt("mode",mode).apply();
                last=-1;refresh();
            }).setNegativeButton("取消",null).show();
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    LinearLayout panel;
    <T extends View> T add(T v,int top,int height){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height>0?dp(height):height);
        lp.topMargin=dp(top);panel.addView(v,lp);return v;
    }
    TextView label(int size,int color,int space){
        TextView v=add(new TextView(this),space,-2);
        v.setGravity(Gravity.CENTER);v.setTextSize(size);v.setTextColor(color);
        v.setLineSpacing(0,1.24f);v.setIncludeFontPadding(false);
        return v;
    }
    Button button(boolean filled){return add(action(filled),filled?30:6,-2);}
    Button action(boolean filled){
        Button b=new Button(this);
        b.setTextColor(filled?Color.WHITE:GREEN);b.setTextSize(17);
        b.setAllCaps(false);b.setStateListAnimator(null);
        b.setMinimumHeight(dp(54));b.setPadding(dp(12),dp(13),dp(12),dp(13));
        GradientDrawable d=new GradientDrawable();d.setCornerRadius(dp(16));d.setColor(filled?GREEN:Color.TRANSPARENT);
        GradientDrawable mask=new GradientDrawable();mask.setColor(Color.WHITE);mask.setCornerRadius(dp(16));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(filled?0x44ffffff:0x18006957),d,mask));
        return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(!Privacy.accepted(this)){Privacy.welcome(this);return;}
        initialize(state);
    }
    void initialize(Bundle state){
        scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout root=new LinearLayout(this);
        boolean wide=getResources().getConfiguration().screenWidthDp>=720;
        root.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        root.addView(scroll,new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,1));
        queuePanel=new QueuePanel(this);
        root.addView(queuePanel,new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,wide?1.1f:1f));
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets z=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(z.left,z.top,z.right,z.bottom);return i;
        });
        outer=new LinearLayout(this){
            @Override protected void onMeasure(int w,int h){
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(dp(480),MeasureSpec.getSize(w)),MeasureSpec.EXACTLY),h);
            }
        };
        outer.setGravity(Gravity.CENTER);outer.setOrientation(LinearLayout.VERTICAL);
        ScrollView.LayoutParams body=new ScrollView.LayoutParams(-1,-2);
        body.gravity=Gravity.CENTER_HORIZONTAL;scroll.addView(outer,body);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(32),dp(36),dp(32),dp(56));outer.addView(panel,new LinearLayout.LayoutParams(-1,-2));
        ImageView logo=add(new ImageView(this),0,72);
        logo.setImageResource(R.drawable.mark);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        english=getSharedPreferences(PREFS,MODE_PRIVATE).getBoolean(ENGLISH,false);
        mode=getSharedPreferences(PREFS,0).getInt("mode",0);
        if(mode==0&&defaultLanguage()!=0)english=defaultLanguage()==2;
        title=label(26,INK,20);title.setTypeface(Typeface.DEFAULT_BOLD);
        description=label(16,MUTED,10);description.setMaxLines(3);description.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        description.setMinHeight(dp(48));
        description.setOnClickListener(v->chooseLanguage());
        bar=add(new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),20,12);bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(GREEN));
        primary=button(true);
        folderButton=button(false);folderButton.setText("导入视频文件夹");folderButton.setTextSize(15);
        folderButton.setOnClickListener(v->pick(FOLDER));
        secondary=button(false);hint=label(14,MUTED,13);
        Models.clean(this);
        model=button(false);model.setTextSize(14);model.setOnClickListener(v->options());
        primary.setOnClickListener(v->{
            Thread t=Models.worker;
            if(t!=null){Models.cancel();refresh();return;}
            if((Job.state==Job.IDLE||Job.state==Job.SAVED||Job.state==Job.ERROR)&&needed()>=0){download(needed());return;}
            switch(Job.state){
                case Job.RUN:
                    try{Job.control(this,Job.queue,-1,false);}
                    catch(RuntimeException error){say("无法保存暂停状态，请检查存储空间");}
                    refresh();break;
                case Job.READY: pick(TREE);break;
                case Job.IDLE:case Job.SAVED:case Job.ERROR:pick(OPEN);break;
            }
        });
        secondary.setOnClickListener(v->{if(Job.state==Job.IDLE)pick(AUTHORIZE);else if(Job.state==Job.READY||Job.state==Job.SAVED||Job.pendingSave())pick(SAVE);});
        setContentView(root);
        if(!Job.recover(this))Draft.restore(this);
        if(state==null)receive(getIntent());
        else{
            pendingOffset=state.getString("offsetFile");
            Uri saved=state.getParcelable("selected");
            batch=state.getParcelableArrayList("batch");lanes=state.getInt("lanes",1);
            if(valid(saved)&&state.getBoolean("appending")){
                appending=true;selected=saved;resumePlan=state.getBoolean("resumePlan");
            }else if(valid(saved)&&Job.state!=Job.READY&&Job.state!=Job.RUN&&Job.state!=Job.WRITING)
                select(saved,state.getString("display"),state.getLong("length"),batch,lanes);
            if(selected!=null){parents=state.getStringArray("parents");targets=state.getParcelableArrayList("destinations");titles=state.getStringArrayList("selectedTitles");}
        }
    }
    private int playbackTicket;
    void play(LiveQueue<Job.Item> queue,int index){
        if(queue!=Job.queue||queue.removed(index)||Job.subtitles)return;
        Privacy.playback(this,()->openVideo(queue,index));
    }
    private void openVideo(LiveQueue<Job.Item> queue,int index){
        if(!started||isFinishing()||!Privacy.accepted(this)||queue!=Job.queue||queue.removed(index)||Job.subtitles)return;
        int ticket=++playbackTicket;
        Job.Item item=queue.get(index);
        metadata.execute(()->{
            Intent prepared;
            try{prepared=Playback.prepare(getApplicationContext(),item);}
            catch(Exception unavailable){prepared=null;}
            Intent request=prepared;
            main.post(()->{
                if(ticket!=playbackTicket||!started||isFinishing()||isDestroyed()||queue!=Job.queue||queue.removed(index))return;
                if(request==null)say("无法读取视频，请检查文件和目录授权");
                else if(!Playback.launch(this,request))say("无法打开视频，请检查播放器和文件权限");
            });
        });
    }
    void say(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);if(panel==null)setIntent(i);else receive(i);}
    void receive(Intent i){
        if(!Privacy.accepted(this))return;
        if(i==null||(!Intent.ACTION_SEND.equals(i.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())))return;
        if(appending||planning||Job.state==Job.READY||(busy()&&Job.state!=Job.RUN)){
            say("请先完成当前操作");return;
        }
        if(Job.state==Job.RUN&&Job.subtitles){say("当前队列正在处理 SRT");return;}
        try{
            java.util.LinkedHashSet<Uri> files=new java.util.LinkedHashSet<>();
            if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){
                java.util.ArrayList<Uri> shared=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(shared!=null)for(Uri file:shared)if(valid(file))files.add(file);
            }else{
                Uri file=i.getParcelableExtra(Intent.EXTRA_STREAM);
                if(valid(file))files.add(file);
            }
            ClipData clips=i.getClipData();
            for(int n=0;clips!=null&&n<clips.getItemCount();n++){
                Uri file=clips.getItemAt(n).getUri();
                if(valid(file))files.add(file);
            }
            if(files.isEmpty()&&valid(i.getData()))files.add(i.getData());
            if(files.isEmpty()){say("请分享本地视频文件");return;}
            if(files.size()>100){say("每批最多 100 个文件");return;}
            boolean more=Job.state==Job.RUN;
            if(!more)videoMode();
            ClipData media=null;
            for(Uri file:files){
                if(media==null)media=ClipData.newRawUri("video",file);
                else media.addItem(new ClipData.Item(file));
            }
            Intent request=new Intent();request.setClipData(media);
            onActivityResult(more?MORE:selected!=null?ADD:OPEN,RESULT_OK,request);
        }catch(Exception e){say("无法读取分享的文件，请直接选择视频。");}
    }
    static final int FOLDER=14,OFFSET_INPUT=15,OFFSET_OUTPUT=16;
    Button folderButton;
    private String pendingOffset;
    private void videoMode(){
        if(mode==2){
            if(selected!=null)clearSelection();
            mode=0;english=defaultLanguage()==2;
            getSharedPreferences(PREFS,0).edit().putInt("mode",0).putBoolean(ENGLISH,english).apply();
        }
    }
    private void importTree(Uri tree){
        if(!DocumentsContract.isTreeUri(tree))return;
        FilesIO.remember(this,tree);
        boolean authorized=false;
        for(UriPermission p:getContentResolver().getPersistedUriPermissions())
            if(tree.equals(p.getUri())&&p.isReadPermission()&&p.isWritePermission())authorized=true;
        if(!authorized){say("请允许文件夹的持久读写权限");return;}
        int token=revision;
        boolean more=Job.state==Job.RUN;
        say("正在扫描视频和同名字幕");
        metadata.execute(()->{
            FolderVideos found;
            try{found=FolderVideos.scan(getApplicationContext(),tree);}
            catch(Exception e){main.post(()->say("无法扫描，请检查文件夹权限"));return;}
            main.post(()->{
                if(isDestroyed()||isFinishing()||token!=revision||Job.state==Job.READY)return;
                String summary="找到 "+found.videos.size()+" 个视频，跳过 "+found.skipped+" 个同名字幕或重复任务";
                if(found.more)summary+="。本批最多 100 个，处理后可再次导入";
                if(found.unreadable>0)summary+="。"+found.unreadable+" 个目录不可读";
                say(summary);
                if(found.videos.isEmpty())return;
                if(more&&Job.state==Job.RUN&&!Job.subtitles){
                    java.util.ArrayList<Job.Item> files=new java.util.ArrayList<>();
                    for(int n=0;n<found.names.size();n++)
                        files.add(new Job.Item(found.videos.get(n),found.folders.get(n),found.names.get(n),false).language(defaultLanguage()));
                    try{
                        int count=Job.append(files);
                        if(count>=0){Job.wake(this);say("已添加 "+count+" 个视频");refresh();return;}
                    }catch(RuntimeException e){say("无法保存队列，请检查存储空间");return;}
                }
                if(busy()){say("队列状态已变化，请再次导入");return;}
                videoMode();
                select(found.videos.get(0),found.names.get(0),0,found.videos.size()>1?found.videos:null,preferred());
                targets=found.folders;titles=found.names;
            });
        });
    }
    void offset(Job.Item item){
        metadata.execute(()->{
            Uri source;
            try{source=Playback.subtitle(this,item);}catch(Exception e){source=null;}
            Uri file=source;
            main.post(()->{
                if(!started||isDestroyed())return;
                if(file==null)say("未找到字幕，请检查文件及授权");
                else offsetDialog(file,item.output);
            });
        });
    }
    private void offsetDialog(Uri input,String name){
        EditText seconds=new EditText(this);
        seconds.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        seconds.setFilters(new InputFilter[]{new InputFilter.LengthFilter(10)});
        seconds.setHint("秒，例如 0.5");seconds.setSingleLine();
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24),dp(6),dp(24),0);
        RadioGroup direction=new RadioGroup(this);direction.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton early=new RadioButton(this),late=new RadioButton(this);
        early.setText("提前");late.setText("延后");direction.addView(early);direction.addView(late);
        early.setChecked(true);
        box.addView(direction);box.addView(seconds);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("调整字幕时间")
            .setMessage("提前到零点以前的部分会截去，原文件不变。")
            .setView(box).setNegativeButton("取消",null).setPositiveButton("另存副本",null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            long ms;
            try{
                ms=new java.math.BigDecimal(seconds.getText().toString().trim().replace(',','.')).movePointRight(3).longValueExact();
                if(ms<=0||ms>359999999)throw new ArithmeticException();
            }catch(RuntimeException e){seconds.setError("输入正秒数，最多三位小数");return;}
            dialog.dismiss();
            long delta=early.isChecked()?-ms:ms;
            metadata.execute(()->{
                try{
                    String shifted=SrtInput.shift(getContentResolver().openInputStream(input),delta);
                    java.io.File temp=java.io.File.createTempFile("offset-",".srt",getCacheDir());
                    try(java.io.FileOutputStream out=new java.io.FileOutputStream(temp)){
                        out.write(shifted.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    main.post(()->{
                        if(!started||isDestroyed()){temp.delete();return;}
                        pendingOffset=temp.getName();
                        String suggestion=FilesIO.subtitleName(name).replaceFirst("(?i)\\.srt$","")+".shifted.srt";
                        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-subrip")
                            .putExtra(Intent.EXTRA_TITLE,suggestion),OFFSET_OUTPUT);}
                        catch(Exception e){temp.delete();pendingOffset=null;say("无法打开系统保存窗口");}
                    });
                }catch(Exception e){main.post(()->say("无法调整，请检查 UTF-8 SRT 和偏移量"));}
            });
        });
    }
    private void saveOffset(Uri target){
        if(pendingOffset==null)return;
        java.io.File temp=new java.io.File(getCacheDir(),pendingOffset);pendingOffset=null;
        metadata.execute(()->{
            try{
                if(target==null)return;
                try(java.io.OutputStream out=getContentResolver().openOutputStream(target,"wt")){
                    java.nio.file.Files.copy(temp.toPath(),out);
                }
                main.post(()->say("已保存调轴字幕"));
            }catch(Exception e){main.post(()->say("保存失败，请检查目录权限和剩余空间"));}
            finally{temp.delete();}
        });
    }
    boolean valid(Uri u){return u!=null&&"content".equals(u.getScheme())&&!TextUtils.isEmpty(u.getAuthority());}
    void download(int index){
        if(!Privacy.accepted(this))return;
        if(busy()||Job.state==Job.READY)return;
        new AlertDialog.Builder(this).setTitle("从 GitHub 下载模型")
            .setMessage("下载或续传会向 GitHub 及其境外下载节点发送网络请求，对方可见 IP、请求头、模型路径和续传位置。视频和字幕留在本机。")
            .setNegativeButton("取消",null).setNeutralButton("手动导入",(d,w)->pick(5+index))
            .setPositiveButton("同意并下载",(d,w)->{
                if(!busy()&&Privacy.accepted(this)){ModelDownload.start(this,index);notifications();refresh();}
            }).show();
    }
    void options(){
        if(Job.state==Job.RUN){new AlertDialog.Builder(this).setItems(new String[]{"默认语言","隐私与数据"},
            (d,i)->{if(i==0)defaultDialog();else Privacy.controls(this);}).show();return;}
        if(busy()||Job.state==Job.READY)return;
        boolean active=Models.active(this);
        String[] items={"日语识别 · ASR-ja.zip","英语识别 · ASR-en.zip","翻译 · Hy-MT3.gguf","自带翻译模型 · GGUF","默认语言 · "+LANGUAGES[defaultLanguage()],"调整 SRT 时间","隐私与数据"};
        for(int i=0;i<3;i++)items[i]+=HaasFiles.pack(i).ready(this)?"  ✓":"";
        if(active)items[3]+="  ✓";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("设置")
            .setItems(items,(d,i)->{
                if(i==6){Privacy.controls(this);return;}
                if(i==5){pick(OFFSET_INPUT);return;}
                if(i==4){defaultDialog();return;}
                if(i==3||HaasFiles.pack(i).ready(this)){pick(i==3?MODEL:5+i);return;}
                new AlertDialog.Builder(this).setTitle(items[i])
                    .setPositiveButton(ModelDownload.button(this,i),(x,w)->download(i))
                    .setNegativeButton("手动导入",(x,w)->pick(5+i)).show();
            })
            .setNegativeButton("关闭",null);
        if(active)dialog.setNeutralButton("移除自带模型",(d,w)->new AlertDialog.Builder(this)
            .setMessage("移除导入的 GGUF 副本？原文件会保留。").setNegativeButton("取消",null)
            .setPositiveButton("移除",(x,y)->{if(!busy()){Models.reset(this);last=-1;refresh();}}).show());
        dialog.show();
    }
    boolean busy(){return Models.worker!=null||Job.worker!=null||Job.state==Job.RUN||Job.state==Job.WRITING;}
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putString("offsetFile",pendingOffset);state.putStringArrayList("selectedTitles",titles);
        if(selected!=null){
            state.putBoolean("resumePlan",planning||resumePlan);state.putBoolean("appending",appending);state.putParcelable("selected",selected);
            state.putStringArray("parents",parents);state.putParcelableArrayList("destinations",targets);
            state.putParcelableArrayList("batch",batch);state.putInt("lanes",lanes);
            state.putString("display",display);
            state.putLong("length",duration);
        }
    }
    private void clearSelection(){
        revision++;resumePlan=false;appending=false;planning=false;parents=null;targets=null;
        if(lookup!=null)lookup.cancel(true);
        if(timeout!=null)main.removeCallbacks(timeout);
        lookup=null;timeout=null;batch=null;lanes=preferred();selected=null;display=null;duration=0;
        last=-1;
    }
    @Override protected void onDestroy(){
        if(panel!=null)clearSelection();
        super.onDestroy();
    }
    private void select(Uri uri,String known,long ms){select(uri,known,ms,null,preferred());}
    private void select(Uri uri,String known,long ms,java.util.ArrayList<Uri> files,int parallel){
        clearSelection();batch=files;lanes=parallel;
        selected=uri;display=known;duration=ms;
        if(review==null){
            review=new ConfirmationView(this);
            outer.addView(review,new LinearLayout.LayoutParams(-1,-1));
        }
        scroll.scrollTo(0,0);
        refresh();
        if(known!=null&&ms!=0)return;
        final int current=revision;
        Context app=getApplicationContext();
        WeakReference<MainActivity> owner=new WeakReference<>(this);
        Handler ui=main;
        timeout=()->{
            if(revision!=current)return;
            if(display==null)display="";
            if(duration==0)duration=-1;
            refresh();
        };
        ui.postDelayed(timeout,3000);
        lookup=metadata.submit(()->{
            if(known==null){
                String name=FilesIO.displayName(app,uri);
                ui.post(()->deliver(owner,current,name,0));
            }
            if(!Thread.currentThread().isInterrupted()){
                long length=FilesIO.duration(app,uri);
                ui.post(()->deliver(owner,current,null,length));
            }
        });
    }
    private static void deliver(WeakReference<MainActivity> owner,int current,String name,long length){
        MainActivity a=owner.get();
        if(a==null||a.revision!=current||a.selected==null)return;
        if(name!=null)a.display=name;
        if(length!=0){
            a.duration=length;
            if(a.timeout!=null)a.main.removeCallbacks(a.timeout);
        }
        a.refresh();
    }
    void confirm(){
        if(!started||selected==null||display==null||busy()||Job.state==Job.READY)return;
        if(needed()>=0){
            say("请下载或手动导入所需模型。");options();return;
        }
        if(targets!=null&&titles!=null&&!targets.contains(null))launch();else plan();
    }
    private void launch(){
        Uri u=selected;
        Intent request=new Intent(this,Job.class).putExtra("auto",mode==0&&defaultLanguage()==0).putExtra(Job.ENGLISH,mode==0&&defaultLanguage()!=0?defaultLanguage()==2:english).putExtra("original",original()).putExtra("srt",mode==2);
        java.util.List<Uri> inputs=batch==null?java.util.Collections.singletonList(u):batch;
        if(appending){
            if(Job.cancelled||Job.state==Job.READY){clearSelection();refresh();return;}
            if(Job.state==Job.RUN){
                java.util.ArrayList<Job.Item> items=new java.util.ArrayList<>();
                for(int n=0;n<inputs.size();n++)
                    items.add(new Job.Item(inputs.get(n),targets.get(n),titles.get(n),Job.subtitles).language(Job.subtitles?(english?2:1):defaultLanguage()));
                int added;
                try{added=Job.append(items);Job.wake(this);}catch(RuntimeException e){clearSelection();say("无法保存队列，请检查剩余空间");refresh();return;}
                if(added<0){
                    int token=revision;
                    main.postDelayed(()->{if(appending&&revision==token){if(started)launch();else resumePlan=true;}},100);
                    return;
                }
                say(added==0?"文件已在队列中":"已添加 "+added+" 个文件");
                clearSelection();refresh();return;
            }
        }
        ClipData clips=ClipData.newRawUri("video",u);
        for(int n=1;n<inputs.size();n++)clips.addItem(new ClipData.Item(inputs.get(n)));
        request.setClipData(clips);
        request.putParcelableArrayListExtra("folders",targets).putExtra("lanes",lanes)
            .putStringArrayListExtra("titles",titles);
        String source=display;
        long length=duration;
        clearSelection();
        Job.reset();Job.cancelled=false;Job.file=u;Job.msg="准备音轨";Job.state=Job.RUN;
        try{
            if(startForegroundService(request
                    .putExtra(Job.SOURCE_NAME,source).putExtra(Job.DURATION,length).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))==null)
                throw new IllegalStateException();
            if(mode==1||mode==3){
                // A manual video choice is scoped to this batch.
                mode=0;english=defaultLanguage()==2;
                getSharedPreferences(PREFS,0).edit().putInt("mode",0).putBoolean(ENGLISH,english).apply();
            }
            notifications();
        }catch(Exception e){Job.msg="请回到应用内重新选择视频。";Job.state=Job.ERROR;}
        refresh();
    }
    void pick(int kind){
        if(!Privacy.accepted(this))return;
        if((busy()&&!(kind==SAVE&&Job.pendingSave())&&kind!=MORE&&kind!=FOLDER&&!(kind==GRANT&&appending))||((kind==OPEN||(kind>=MODEL&&kind<OUTPUT))&&Job.state==Job.READY))return;
        Intent i;
        if((kind>=MODEL&&kind<OUTPUT))i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        else if(kind==OPEN||kind==ADD||kind==MORE)i=new Intent(Intent.ACTION_OPEN_DOCUMENT).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,(kind==MORE?Job.subtitles:mode==2)?new String[]{"*/*"}:new String[]{"video/*","audio/*","application/ogg","application/x-matroska","application/octet-stream","application/vnd.rn-realmedia","application/vnd.rn-realmedia-vbr","application/mxf","application/mp4"});
        else if(kind==OFFSET_INPUT)i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        else if(kind==FOLDER||kind==TREE||kind==OUTPUT||kind==GRANT||kind==AUTHORIZE)i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|
                          Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        else i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/x-subrip").putExtra(Intent.EXTRA_TITLE,Job.name);
        try{
            if(kind==TREE||kind==SAVE||kind==OUTPUT){
                Uri hint=FilesIO.suggested(kind==OUTPUT?selected:Job.file);
                if(hint!=null)i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,hint);
            }
            if(kind==GRANT&&targets!=null&&targets.contains(null)){
                String id=parents[targets.indexOf(null)];
                if(id!=null)i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri(FilesIO.STORAGE,id));
            }
            startActivityForResult(i,kind);
        }catch(Exception e){if(kind==GRANT&&appending)clearSelection();if(kind==TREE)pick(SAVE);else say("请启用系统文件选择器后重试。");}
    }
    @Override protected void onActivityResult(int kind,int result,Intent data){
        super.onActivityResult(kind,result,data);
        if(panel==null||!Privacy.accepted(this))return;
        if(kind==OFFSET_OUTPUT){saveOffset(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if((kind==FOLDER||kind==OFFSET_INPUT)&&result==RESULT_OK&&data!=null&&valid(data.getData())){
            if(kind==FOLDER)importTree(data.getData());
            else offsetDialog(data.getData(),FilesIO.displayName(this,data.getData()));
            return;
        }
        if(result!=RESULT_OK||data==null){
            if(kind==GRANT&&appending){clearSelection();refresh();}
            return;
        }
        if(kind==SAVE&&Job.pendingSave()&&data.getData()!=null){
            Job.saveCopy(this,data.getData());refresh();return;
        }
        if(busy()&&kind!=MORE&&kind!=FOLDER&&!(kind==GRANT&&appending))return;
        if(kind==OPEN||kind==ADD||kind==MORE){
            if(Job.state==Job.READY)return;
            ClipData clips=data.getClipData();
            java.util.LinkedHashSet<Uri> files=new java.util.LinkedHashSet<>();
            if(kind==ADD){
                if(selected==null)return;
                if(batch==null)files.add(selected);else files.addAll(batch);
            }
            if(clips==null&&valid(data.getData()))files.add(data.getData());
            for(int n=0;clips!=null&&n<clips.getItemCount();n++){
                Uri item=clips.getItemAt(n).getUri();
                if(!valid(item)){say("请选择可读取的视频。");return;}
                files.add(item);
            }
            if(files.size()>100){say("每批最多 100 个文件。");return;}
            if(!files.isEmpty()){
                if(kind==MORE){
                    if(Job.cancelled)return;
                    clearSelection();appending=true;selected=files.iterator().next();
                    batch=new java.util.ArrayList<>(files);
                    plan();return;
                }
                select(files.iterator().next(),null,0,files.size()>1?new java.util.ArrayList<>(files):null,kind==ADD?lanes:preferred());
                return;
            }
        }
        Uri u=data.getData();
        if(!valid(u)){say("请选择本地文件或文件夹。");return;}
        if((kind==OPEN||(kind>=MODEL&&kind<OUTPUT))&&Job.state==Job.READY)return;
        if((kind>=MODEL&&kind<OUTPUT)){Models.start(this,u,english,kind-5);last=-1;refresh();return;}
        if(kind==AUTHORIZE){
            if(DocumentsContract.isTreeUri(u)){
                FilesIO.remember(this,u);
                boolean ok=false;
                for(UriPermission permission:getContentResolver().getPersistedUriPermissions())
                    if(permission.getUri().equals(u)&&permission.isReadPermission()&&permission.isWritePermission())ok=true;
                say(ok?"已记住目录授权":"未获得持久读写权限");
            }
            return;
        }
        if(kind==GRANT){if(DocumentsContract.isTreeUri(u))granted(u);return;}
        if(kind==OUTPUT){
            if(selected==null||Job.state==Job.READY||!DocumentsContract.isTreeUri(u))return;
            if(batch!=null)return;
            final int generation=revision;
            String filename=FilesIO.subtitleName(display==null?"":display);
            Uri video=selected;
            metadata.execute(()->{
                String info;
                try{
                    String found=Origins.existing(this,u,filename);
                    info=found==null?"未找到同名字幕。":"已有同名字幕。\n"+found;
                    if(FilesIO.sameParent(video,u))FilesIO.remember(this,u);
                }catch(Exception e){info="无法检查该文件夹。";}
                String label=info;
                main.post(()->{
                    if(generation==revision&&started&&!isFinishing())
                        new AlertDialog.Builder(this).setTitle(filename).setMessage(label).setPositiveButton("关闭",null).show();
                });
            });
            return;
        }
        if(kind==OPEN){select(u,null,0);return;}
        if(selected!=null)return;
        if((kind!=TREE&&kind!=SAVE)||Job.body.isEmpty()){say("字幕已过期，请重新选择视频。");return;}
        Context app=getApplicationContext();int previous=Job.state;
        Job.state=Job.WRITING;Job.msg="正在保存";refresh();
        new Thread(()->{
            int next=previous;String msg;
            try{
                if(kind==TREE){
                    String existing=Origins.existing(app,u,Job.name);
                    if(existing!=null){Job.msg="同名字幕已存在 · "+existing;Job.state=Job.READY;return;}
                    FilesIO.saveIn(app,u,Job.name,Job.body);
                    boolean same=FilesIO.sameParent(Job.file,u);
                    if(same)FilesIO.remember(app,u);
                    msg=same?"已保存到视频所在文件夹":"已保存到所选文件夹";
                }else{FilesIO.write(app,u,Job.body);msg="已保存到所选位置";}
                Draft.discard(app);
                next=Job.SAVED;
            }catch(FilesIO.Exists e){msg="已有同名字幕，请另存一份。";}
            catch(Exception e){msg="未能写入，请另存到可写位置。";}
            Job.msg=msg;Job.state=next;
        },"subtitle-save").start();
    }
    @Override protected void onStart(){
        super.onStart();started=true;
        if(panel!=null)activate();
    }
    void activate(){
        if(!Privacy.accepted(this))return;
        Job.wake(this);refresh();
        if(resumePlan&&selected!=null){resumePlan=false;plan();}
    }
    @Override protected void onStop(){playbackTicket++;started=false;main.removeCallbacks(tick);super.onStop();}
    final Runnable tick=this::refresh;
    void refresh(){
        if(!started||panel==null)return;
        main.removeCallbacks(tick);
        Thread importing=Models.worker;
        if(!appending&&selected!=null&&(Job.state==Job.RUN||Job.state==Job.READY||Job.state==Job.WRITING))clearSelection();
        boolean checking=!appending&&selected!=null&&importing==null;
        queuePanel.render(!checking&&importing==null&&(Job.state==Job.RUN||Job.state==Job.SAVED));
        folderButton.setVisibility(importing==null&&!checking&&(Job.state==Job.IDLE||Job.state==Job.SAVED||Job.state==Job.ERROR)?View.VISIBLE:View.GONE);
        panel.setVisibility(checking?View.GONE:View.VISIBLE);
        if(review!=null)review.setVisibility(checking?View.VISIBLE:View.GONE);
        if(importing!=null){
            last=-1;model.setVisibility(View.GONE);secondary.setVisibility(View.GONE);
            description.setClickable(false);description.setContentDescription(null);title.setText(importing.getName().equals("model-download")?"下载并导入模型":"导入离线模型");description.setText(Models.status);
            boolean fetching=importing.getName().equals("model-download");
            primary.setText(fetching?"暂停下载":"取消");primary.setVisibility(View.VISIBLE);primary.setEnabled(!importing.isInterrupted());
            bar.setVisibility(View.VISIBLE);bar.setIndeterminate(!fetching);if(fetching)bar.setProgress(ModelDownload.progress);hint.setVisibility(View.VISIBLE);
            hint.setText(importing.isInterrupted()?"正在停止":fetching?"暂停后可继续下载":"验证完成前，原模型仍然可用。");
            main.postDelayed(tick,300);return;
        }
        if(mode==0&&defaultLanguage()==0&&selected==null&&Job.state==Job.IDLE&&ModelDownload.missing(this,english?1:0)){
            if(!ModelDownload.missing(this,english?0:1))english=!english;
            else if(hasTranslation())mode=2;
        }
        if(!Models.notice.isEmpty()){say(Models.notice);Models.notice="";last=-1;}
        if(checking){
            review.render(display,duration,english);
            if(mode==0){
                review.language.setText(LANGUAGES[defaultLanguage()]);
                review.languageRow.setContentDescription(LANGUAGES[defaultLanguage()]+"，可手动调整");
            }
            review.hint.setText("保存到源目录 · 首次使用需授权");
            if(mode==2&&display!=null)review.output.setText(SrtInput.output(FilesIO.subtitleName(display)));
            review.batch(batch==null?0:batch.size(),lanes);
            review.generate.setText(original()?"开始识别":"开始翻译");
            if(Job.worker!=null)main.postDelayed(tick,300);
            return;
        }
        int s=Job.state;
        boolean running=s==Job.RUN, ready=s==Job.READY, saved=s==Job.SAVED, writing=s==Job.WRITING;
        if(s!=last){
            last=s;
            model.setVisibility(ready||writing?View.GONE:View.VISIBLE);
            model.setText(running?"设置 · "+LANGUAGES[defaultLanguage()]+" ▾":"设置  ·  离线模型与默认语言");
            title.setText(running?"生成字幕中":ready?"字幕已生成":saved?"字幕已保存":writing?"正在保存":s==Job.ERROR?"未生成字幕":getString(R.string.app_name));
            bar.setVisibility(running?View.VISIBLE:View.GONE);
            primary.setVisibility(writing?View.GONE:View.VISIBLE);
            secondary.setVisibility(s==Job.IDLE||ready||(saved&&!Job.body.isEmpty())?View.VISIBLE:View.GONE);
            secondary.setText(s==Job.IDLE?"预先授权视频目录":ready?"另存为":"另存一份");
            int index=s==Job.IDLE||saved||s==Job.ERROR?needed():-1;
            primary.setText(index>=0?ModelDownload.button(this,index):ready?"选择保存文件夹":running?"暂停队列":mode==2?"选择 SRT（可多选）":s==Job.IDLE?"选择视频（可多选）":"选择其他视频");
            primary.setEnabled(true);
        }
        if(Job.summary!=null&&saved){
            title.setText(Job.body.isEmpty()&&Job.msg.startsWith("同名")?"已有字幕":"队列结束");
            description.setText(Job.name);description.setClickable(true);
            description.setContentDescription("查看处理结果");
            description.setOnClickListener(v->{if(Job.summary!=null)new AlertDialog.Builder(this).setTitle("处理结果").setMessage(Job.summary).setPositiveButton("关闭",null).show();});
            secondary.setVisibility(View.GONE);hint.setText(Job.msg+" · 点上方查看明细");hint.setVisibility(View.VISIBLE);
            return;
        }
        description.setOnClickListener(v->chooseLanguage());
        String name=Job.name;
        boolean selectable=s==Job.IDLE||s==Job.ERROR||saved;
        description.setClickable(selectable);
        description.setTextColor(selectable?GREEN:MUTED);
        String language=mode==0?LANGUAGES[defaultLanguage()]:english?"英语":"日语";
        String text=running&&Job.batchTitle!=null?Job.batchTitle:selectable?language+(mode==2?" SRT":"视频")+" ▾ → "+(original()?"原文字幕":"中文字幕"):name;
        description.setContentDescription(selectable?"切换音轨语言，当前"+language:null);
        if(!TextUtils.equals(description.getText(),text))description.setText(text);
        String info=s==Job.IDLE?(needed()>=0?"仅下载当前所需模型 · 支持后台续传":mode==2?"离线翻译 · 另存为 .zh.srt":"全程离线  ·  生成同名 SRT 文件"):s==Job.ERROR?Job.msg:saved?name+" · "+Job.msg:Job.msg;
        if(running){
            int p=Job.progress;
            LiveQueue<Job.Item> q=Job.queue;
            if(q==null){bar.setIndeterminate(p<0);if(p>=0)bar.setProgress(p);}
            secondary.setVisibility(Job.pendingSave()?View.VISIBLE:View.GONE);
            secondary.setText("另存为");
            primary.setEnabled(q!=null&&q.accepting()&&q.visible()>0);
            if(q!=null)synchronized(q){
                boolean paused=q.paused();
                boolean failed=false;
                if(q.idle())for(int id:q.order())if(!q.removed(id)&&q.get(id).status.startsWith("失败")){failed=true;break;}
                primary.setText(paused?"继续队列":"暂停队列");
                title.setText(paused?(q.active()>0?"正在暂停":"队列已暂停"):failed?"有任务待重试":q.idle()?"任务已暂停":"生成字幕中");
                description.setText("已处理 "+q.done()+" / "+q.visible()+" · 并行 "+q.active());
                Remaining.Total total=Job.total(q,SystemClock.elapsedRealtime());
                bar.setIndeterminate(false);bar.setProgress(total.percent());
                if(!paused&&!q.idle()){
                    title.setText("总进度  "+total.percent()+"%");
                    description.setText(Remaining.format(total.left()));
                    info=total.held==0?"":"预计时间不含 "+total.held+" 个暂停任务";
                }
                if(paused)info="继续时保留单独暂停的任务";
                else if(failed)info="解决问题后点任务旁的「重试」";
                else if(q.idle())info="点视频旁的「继续」恢复处理";
            }
            if(Job.cancelled){primary.setEnabled(false);info="正在取消，请稍候";}
        }
        
        if(!TextUtils.equals(hint.getText(),info))hint.setText(info);
        hint.setVisibility(info.isEmpty()?View.GONE:View.VISIBLE);
        if(running||writing||Job.worker!=null)main.postDelayed(tick,300);
    }
    @Override public void onBackPressed(){
        if(selected!=null){
            if(Models.worker==null){clearSelection();refresh();}
            return;
        }
        if(Job.state==Job.READY){
            new AlertDialog.Builder(this).setMessage("字幕还没有保存，放弃这次结果？")
                .setNegativeButton("返回",null).setPositiveButton("放弃",(d,w)->{if(Job.state==Job.READY){Draft.discard(this);Job.reset();refresh();}}).show();
        }else super.onBackPressed();
    }
}
