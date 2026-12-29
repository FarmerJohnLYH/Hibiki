package app.hibiki;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.util.*;

final class QueuePanel extends LinearLayout {
    final MainActivity a;
    final TextView count,failures,empty;
    final Button activeTab,doneTab,retryAll,clearAll;
    private boolean completed;
    private int lastState=-1;
    final Button parallel,add,folder;
    final ListView list;
    final ArrayList<String> rows=new ArrayList<>();
    final ArrayList<Integer> ids=new ArrayList<>();
    private LiveQueue<Job.Item> shown;
    private boolean interactive;
    private Button action(String label){
        Button button=a.action(false);
        button.setText(label);button.setTextSize(14);
        button.setMaxLines(1);button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(false);
        button.setMinWidth(0);button.setMinimumWidth(0);
        button.setMinHeight(0);button.setMinimumHeight(0);
        button.setPadding(a.dp(6),0,a.dp(6),0);
        return button;
    }
    private void change(LiveQueue<Job.Item> q,int index,boolean remove){
        if(q!=Job.queue)return;
        try{Job.control(a,q,index,remove);}
        catch(RuntimeException error){a.say("操作未保存，请检查存储空间");}
        a.refresh();
    }
    private void choose(LiveQueue<Job.Item> q,int id){
        Job.Item item=q.get(id);
        new android.app.AlertDialog.Builder(a).setTitle("任务语言")
            .setSingleChoiceItems(MainActivity.LANGUAGES,Math.max(0,item.language),(dialog,i)->{
                dialog.dismiss();
                if(i==item.language)return;
                if(i>0&&ModelDownload.missing(a,i-1)){a.say("请先下载"+MainActivity.LANGUAGES[i]+"识别模型");return;}
                Runnable apply=()->{
                    try{if(!Job.changeLanguage(a,q,id,i))a.say("任务状态已变化");}
                    catch(RuntimeException error){a.say("语言未保存，请检查存储空间");}
                    adapter.notifyDataSetChanged();a.refresh();
                };
                if(q.started(id)||item.detected!=0||item.status.startsWith("等待继续")||item.status.startsWith("等待续译"))new android.app.AlertDialog.Builder(a)
                    .setTitle("重新识别这个视频？").setMessage("切换语言会清除本视频的识别和翻译进度。")
                    .setPositiveButton("切换",(d,w)->apply.run()).setNegativeButton("取消",null).show();
                else apply.run();
            }).setNegativeButton("取消",null).show();
    }
    private int dragged=-1;
    private float finger;
    private LiveQueue<Job.Item> source;
    private final android.graphics.drawable.ColorDrawable line=new android.graphics.drawable.ColorDrawable(MainActivity.GREEN);
    private final Runnable scrollDrag=new Runnable(){
        public void run(){
            if(dragged<0||shown!=source||!list.isShown())return;
            int edge=a.dp(48);
            int step=finger<edge?-1:finger>list.getHeight()-edge?1:0;
            if(step!=0&&list.canScrollVertically(step)){
                list.scrollListBy(step*a.dp(6));
                target();
                list.postOnAnimation(this);
            }
        }
    };
    private TextView floating;

    void beginDrag(int id){
        dragged=id;source=shown;
        floating=label(15,0xffffffff);
        floating.setGravity(Gravity.CENTER_VERTICAL);
        floating.setSingleLine();
        floating.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        floating.setPadding(a.dp(16),0,a.dp(16),0);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(a.dp(12));bg.setColor(MainActivity.GREEN);
        floating.setBackground(bg);
        line.setBounds(0,0,0,0);
        list.getOverlay().add(line);
        getOverlay().add(floating);
        adapter.notifyDataSetChanged();
    }
    private void preview(int pos){
        int width=Math.max(1,list.getWidth()),height=a.dp(48);
        int top=Math.max(0,list.getTop()-height-a.dp(4));
        floating.setText("移至第 "+(pos+1)+" 位   ·   "+source.get(dragged).title);
        floating.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        floating.layout(list.getLeft(),top,width+list.getLeft(),top+height);
        floating.setVisibility(VISIBLE);
        invalidate();
    }
    int point(float y){finger=y;return target();}
    private int target(){
        for(int i=0;i<list.getChildCount();i++){
            View child=list.getChildAt(i);
            if(finger>child.getBottom()&&i+1<list.getChildCount())continue;
            int pos=list.getFirstVisiblePosition()+i;
            if(pos>=ids.size())break;
            int id=ids.get(pos);
            int y=ids.indexOf(dragged)<pos?child.getBottom():child.getTop();
            int h=id==dragged?0:a.dp(4);
            y=Math.min(list.getHeight()-h,Math.max(0,y));
            line.setBounds(0,y,list.getWidth(),y+h);
            preview(pos);
            return id;
        }
        return -1;
    }
    void clearDrag(){
        list.removeCallbacks(scrollDrag);
        list.getOverlay().remove(line);
        if(floating!=null)getOverlay().remove(floating);
        floating=null;dragged=-1;source=null;
        adapter.notifyDataSetChanged();
    }
    private boolean drag(View v,DragEvent e){
        if(e.getLocalState()!=this||dragged<0)return false;
        switch(e.getAction()){
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                finger=e.getY();target();list.removeCallbacks(scrollDrag);list.postOnAnimation(scrollDrag);return true;
            case DragEvent.ACTION_DRAG_EXITED:
                list.removeCallbacks(scrollDrag);line.setBounds(0,0,0,0);floating.setVisibility(INVISIBLE);return true;
            case DragEvent.ACTION_DROP:
                finger=e.getY();
                int to=target();
                try{if(to>=0&&source==shown)Job.move(source,dragged,to);}
                catch(RuntimeException error){a.say("顺序未保存，请检查存储空间");}
                clearDrag();a.refresh();return true;
            case DragEvent.ACTION_DRAG_ENDED:clearDrag();return true;
            default:return true;
        }
    }
    @Override protected void onDetachedFromWindow(){clearDrag();super.onDetachedFromWindow();}
    final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return rows.size();}
        public String getItem(int i){return rows.get(i);}
        public long getItemId(int i){return ids.get(i);}
        public boolean hasStableIds(){return true;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout box=(LinearLayout)recycled;
            if(box==null){
                box=new LinearLayout(a);box.setOrientation(VERTICAL);
                box.setPadding(0,a.dp(11),0,0);
                LinearLayout body=new LinearLayout(a);body.setOrientation(VERTICAL);
                LinearLayout heading=new LinearLayout(a);
                TextView number=label(15,MainActivity.MUTED);
                heading.addView(number,new LayoutParams(a.dp(32),-2));
                heading.addView(label(16,MainActivity.INK),new LayoutParams(-2,-2));
                body.addView(heading);
                TextView flow=label(14,MainActivity.MUTED);flow.setPadding(0,a.dp(8),0,a.dp(3));
                LinearLayout steps=new LinearLayout(a);
                steps.addView(flow,new LayoutParams(0,-2,1));
                TextView percent=label(14,MainActivity.GREEN);
                steps.addView(percent);
                body.addView(steps);
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MainActivity.GREEN));
                body.addView(bar,new LayoutParams(-1,a.dp(9)));
                box.addView(body);
                LinearLayout tools=new LinearLayout(a);tools.setGravity(Gravity.CENTER_VERTICAL);
                tools.addView(label(13,MainActivity.GREEN),new LayoutParams(0,-2,1));
                tools.addView(action("暂停"),new LayoutParams(a.dp(52),a.dp(48)));
                Button remove=action("移除");remove.setTextColor(MainActivity.MUTED);
                tools.addView(remove,new LayoutParams(a.dp(52),a.dp(48)));
                Button languageButton=action("智能识别");
                languageButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                languageButton.setPadding(a.dp(12),0,a.dp(5),0);
                languageButton.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.queue_arrow,0);
                languageButton.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
                tools.addView(languageButton,new LayoutParams(a.dp(96),a.dp(48)));
                View handle=new View(a){
                    final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    @Override protected void onDraw(android.graphics.Canvas canvas){
                        float dp=getResources().getDisplayMetrics().density;
                        float x=getWidth()/2f,y=getHeight()/2f;
                        paint.setColor(MainActivity.MUTED);
                        paint.setStrokeWidth(1.5f*dp);
                        paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                        for(int n=-1;n<=1;n++)canvas.drawLine(x-7*dp,y+n*4*dp,x+7*dp,y+n*4*dp,paint);
                    }
                };
                tools.addView(handle,new LayoutParams(a.dp(48),a.dp(48)));
                box.addView(tools);
                int width=a.getResources().getConfiguration().screenWidthDp;
                if(width<600||(width>=720&&width<900)){
                    box.addView(label(13,MainActivity.GREEN),1,new LayoutParams(-1,-2));
                }
            }
            String row=getItem(i);int at=row.lastIndexOf('\n');
            LinearLayout body=(LinearLayout)box.getChildAt(0);
            LinearLayout heading=(LinearLayout)body.getChildAt(0);
            ((TextView)heading.getChildAt(0)).setText(String.valueOf(i+1));
            TextView filename=(TextView)heading.getChildAt(1);
            int gutter=a.dp(ids.size()>=100?40:26);
            heading.getChildAt(0).getLayoutParams().width=gutter;
            for(int k=1;k<body.getChildCount();k++)((LayoutParams)body.getChildAt(k).getLayoutParams()).leftMargin=gutter;
            LinearLayout tools=(LinearLayout)box.getChildAt(box.getChildCount()-1);
            TextView status=(TextView)(box.getChildCount()==3?box.getChildAt(1):tools.getChildAt(0));
            status.setPadding(gutter,0,0,0);
            status.setText(row.substring(at+1));
            Button pause=(Button)tools.getChildAt(1),remove=(Button)tools.getChildAt(2);
            int index=ids.get(i);
            LiveQueue<Job.Item> q=shown;
            Job.Item item=q.get(index);
            boolean playable=!Job.subtitles;
            filename.setText(item.title);
            int underline=android.graphics.Paint.UNDERLINE_TEXT_FLAG;
            filename.setPaintFlags((filename.getPaintFlags()&~underline)|(playable?underline:0));
            filename.setContentDescription(playable?"播放 "+item.title:null);
            filename.setOnClickListener(playable?v->a.play(q,index):null);
            filename.setClickable(playable);
            LinearLayout steps=(LinearLayout)body.getChildAt(1);
            TextView flow=(TextView)steps.getChildAt(0);
            ProgressBar bar=(ProgressBar)body.getChildAt(2);
            boolean show=interactive&&!q.finished(index)&&item.result==0&&(q.started(index)||item.eta.percent>0);
            steps.setVisibility(show?VISIBLE:GONE);bar.setVisibility(show?VISIBLE:GONE);
            if(show){
                bar.setProgress(item.eta.percent);
                flow.setText(stages(item.eta.percent));
                ((TextView)steps.getChildAt(1)).setText(item.eta.percent+"%");
            }
            Button lang=(Button)tools.getChildAt(3);
            String language=MainActivity.LANGUAGES[Math.max(0,item.language)];
            if(item.language==0&&item.detected!=0)language="智能·"+MainActivity.LANGUAGES[item.detected];
            boolean editable=interactive&&!item.saving&&item.result==0;
            lang.setText(language);lang.setContentDescription("任务语言 "+language+" "+item.title);
            lang.setVisibility(editable&&!Job.subtitles?VISIBLE:INVISIBLE);
            lang.setOnClickListener(v->choose(q,index));
            View handle=tools.getChildAt(4);
            boolean movable=editable&&!q.finished(index)&&ids.size()>1;
            handle.setVisibility(movable?VISIBLE:INVISIBLE);
            handle.setContentDescription("长按拖动排序 "+item.title);
            box.setAlpha(dragged==index?.35f:1f);
            View.OnLongClickListener dragRow=v->{
                if(shown!=q||q!=Job.queue||q.finished(index)||q.removed(index)||item.saving||item.result!=0||dragged>=0)return false;
                beginDrag(index);
                View.DragShadowBuilder shadow=new View.DragShadowBuilder(){
                    public void onProvideShadowMetrics(android.graphics.Point size,android.graphics.Point touch){
                        size.set(2,2);touch.set(1,1);
                    }
                    public void onDrawShadow(android.graphics.Canvas canvas){}
                };
                if(v.startDragAndDrop(null,shadow,QueuePanel.this,0))return true;
                clearDrag();return true;
            };
            // Non-clickable descendants bubble to the row. Buttons still own short taps.
            for(View target:new View[]{box,filename,handle,pause,remove,lang}){
                target.setOnLongClickListener(movable?dragRow:null);
                target.setLongClickable(movable);
            }
            boolean held=q.paused(index);
            boolean adjust=item.result==1||item.result==2;
            boolean failed=item.status.startsWith("失败");
            status.setTextColor(failed?0xffb3261e:MainActivity.GREEN);
            String action=adjust?"调轴":failed?"重试":held?"继续":"暂停";
            pause.setText(action);
            pause.setContentDescription(action+" "+item.title);
            pause.setVisibility(adjust||interactive&&!q.finished(index)&&!item.saving?VISIBLE:INVISIBLE);
            pause.setOnClickListener(v->{
                if(adjust)a.offset(item);
                else if(!failed||q.paused(index))change(q,index,false);
            });
            remove.setEnabled(!item.saving);
            remove.setContentDescription("移除 "+item.title);
            remove.setOnClickListener(v->new android.app.AlertDialog.Builder(a).setTitle("移出队列？")
                .setMessage(item.title+"\n\n移除后会清除该任务的断点，原文件和已保存的字幕会保留。")
                .setNegativeButton("取消",null).setPositiveButton("移除",(d,w)->change(q,index,true)).show());
            return box;
        }
    };
    static CharSequence stages(int pct){
        String path=Job.subtitles?"翻译 → 生成字幕":Job.sourceOnly?"识别 → 生成字幕":"识别 → 翻译 → 生成字幕";
        String current=pct>=99?"生成字幕":Job.subtitles||(!Job.sourceOnly&&pct>=55)?"翻译":"识别";
        android.text.SpannableString s=new android.text.SpannableString(path);
        int start=path.indexOf(current);
        s.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.GREEN),start,start+current.length(),33);
        s.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),start,start+current.length(),33);
        return s;
    }
    TextView label(int size,int color){
        TextView t=new TextView(a);t.setTextSize(size);t.setTextColor(color);return t;
    }
    QueuePanel(MainActivity activity){
        super(activity);a=activity;
        setOrientation(VERTICAL);setPadding(a.dp(18),a.dp(8),a.dp(18),a.dp(12));
        setBackgroundColor(0xfff1f6f4);
        LinearLayout header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);
        count=label(16,MainActivity.INK);count.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(count,new LayoutParams(0,-2,1));
        parallel=a.action(false);parallel.setTextSize(14);
        parallel.setOnClickListener(v->a.chooseLanes());
        header.addView(parallel);addView(header);
        LinearLayout tabs=new LinearLayout(a);
        activeTab=action("进行中");doneTab=action("已完成");
        tabs.addView(activeTab,new LayoutParams(0,a.dp(48),1));
        tabs.addView(doneTab,new LayoutParams(0,a.dp(48),1));
        activeTab.setOnClickListener(v->select(false));
        doneTab.setOnClickListener(v->select(true));
        addView(tabs);
        LinearLayout actions=new LinearLayout(a);actions.setGravity(Gravity.CENTER_VERTICAL);
        failures=label(14,0xffb3261e);
        actions.addView(failures,new LayoutParams(0,-2,1));
        retryAll=action("全部重试");clearAll=action("全部清除");
        clearAll.setTextColor(MainActivity.MUTED);
        actions.addView(retryAll,new LayoutParams(a.dp(86),-1));
        actions.addView(clearAll,new LayoutParams(a.dp(86),-1));
        addView(actions,new LayoutParams(-1,a.dp(48)));
        retryAll.setOnClickListener(v->bulk(shown,new ArrayList<>(ids),false,true));
        clearAll.setOnClickListener(v->confirmClear());
        empty=label(15,MainActivity.MUTED);empty.setGravity(Gravity.CENTER);
        addView(empty,new LayoutParams(-1,0,1));
        list=new ListView(a);list.setOnDragListener(this::drag);list.setAdapter(adapter);list.setDividerHeight(1);
        addView(list,new LayoutParams(-1,0,1));
        LinearLayout footer=new LinearLayout(a);
        add=a.action(true);add.setOnClickListener(v->a.pick(MainActivity.MORE));
        footer.addView(add,new LayoutParams(0,-2,1));
        folder=action("导入文件夹");folder.setOnClickListener(v->a.pick(MainActivity.FOLDER));
        footer.addView(folder,new LayoutParams(a.dp(110),-1));addView(footer);
        setVisibility(GONE);
    }
    private void select(boolean done){
        if(dragged>=0||completed==done)return;
        completed=done;rows.clear();ids.clear();a.refresh();list.setSelection(0);
    }
    private void tab(Button b,boolean selected){
        if(b.getTag()!=null&&b.isSelected()==selected)return;
        b.setTag(Boolean.TRUE);b.setSelected(selected);
        b.setTextColor(selected?MainActivity.GREEN:MainActivity.MUTED);
        b.setTypeface(selected?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        android.graphics.drawable.LayerDrawable line=new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{new android.graphics.drawable.ColorDrawable(selected?MainActivity.GREEN:0x18000000)});
        line.setLayerHeight(0,a.dp(selected?3:1));line.setLayerGravity(0,Gravity.BOTTOM|Gravity.FILL_HORIZONTAL);
        b.setBackground(line);
    }
    private void bulk(LiveQueue<Job.Item> q,List<Integer> snapshot,boolean done,boolean retry){
        try{
            int n=Job.bulk(a,q,snapshot,done,retry);
            if(n==0)a.say("任务状态已变化");
            else if(!retry&&n<snapshot.size())a.say("已跳过状态变化或正在保存的任务");
        }catch(RuntimeException e){a.say("操作未保存，请检查存储空间");}
        a.refresh();
    }
    private void confirmClear(){
        boolean done=completed;
        LiveQueue<Job.Item> q=shown;
        List<Integer> snapshot=new ArrayList<>(ids);
        new android.app.AlertDialog.Builder(a)
            .setTitle("清除"+snapshot.size()+"个"+(done?"已完成":"进行中")+"任务？")
            .setMessage((done?"仅移除已完成记录。":"将停止对应任务并清除断点，正在保存的任务会跳过。")+"原文件和已保存的字幕会保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->bulk(q,snapshot,done,false)).show();
    }
    void render(boolean visible){
        LiveQueue<Job.Item> q=Job.queue;
        if(q==null||!visible||q.visible()==0){setVisibility(GONE);return;}
        setVisibility(VISIBLE);
        boolean running=Job.state==Job.RUN;
        List<Integer> order=q.order();
        int n=q.active();
        int done=0,bad=0;
        List<Integer> active=new ArrayList<>(),saved=new ArrayList<>();
        synchronized(q){
            for(int id:order){
                if(q.removed(id))continue;
                Job.Item item=q.get(id);
                if(item.complete()){saved.add(id);done++;}
                else{
                    active.add(id);
                    if(q.paused(id)&&item.status.startsWith("失败"))bad++;
                }
            }
            if(shown!=q||lastState!=Job.state)completed=active.isEmpty()&&!saved.isEmpty();
            if(completed)saved.sort((x,y)->Long.compare(q.get(y).sequence,q.get(x).sequence));
        }
        lastState=Job.state;
        order=completed?saved:active;
        count.setText("任务队列");
        activeTab.setText("进行中 "+active.size());doneTab.setText("已完成 "+done);
        tab(activeTab,!completed);tab(doneTab,completed);
        failures.setText(!completed&&bad>0?bad+" 项失败":"");
        retryAll.setVisibility(!completed&&bad>0&&running?VISIBLE:GONE);
        clearAll.setVisibility(order.isEmpty()?GONE:VISIBLE);
        empty.setText(completed?"暂无已完成任务":"暂无进行中的任务");
        empty.setVisibility(order.isEmpty()?VISIBLE:GONE);
        list.setVisibility(order.isEmpty()?GONE:VISIBLE);
        if(dragged>=0&&(shown!=q||!order.contains(dragged)))clearDrag();
        parallel.setText((q.mode()==0?"智能 · ":"")+"并行 "+(n>q.limit()?n+" → "+q.limit():n+"/"+q.limit())+(running?" ▾":""));
        parallel.setEnabled(running&&!Job.cancelled);
        add.setVisibility(running?VISIBLE:GONE);
        add.setEnabled(!Job.cancelled&&!a.appending);
        folder.setVisibility(running&&!Job.subtitles?VISIBLE:GONE);
        folder.setEnabled(add.isEnabled());
        add.setText(a.appending?"正在添加…":Job.subtitles?"＋ 添加 SRT":"＋ 添加视频");
        boolean changed=shown!=q||interactive!=running||rows.size()!=order.size();
        shown=q;interactive=running;
        if(changed){rows.clear();ids.clear();}
        int position=0;
        for(int i:order){
            if(q.removed(i))continue;
            Job.Item item=q.get(i);
            boolean held=q.paused(i)||q.paused();
            String eta=held?"":item.eta.label(android.os.SystemClock.elapsedRealtime());
            String status=item.status;
            if(q.started(i)&&!held&&item.result==0&&!status.startsWith("失败")){
                if(item.saving||item.eta.percent>=99){status="正在保存";eta="";}
                else if(status.startsWith("识别")||status.startsWith("翻译成中文"))status="";
            }
            if(!q.finished(i)&&!item.saving&&item.result==0){
                if(held&&!status.startsWith("失败")){
                    String suffix=status.startsWith("等待")&&status.contains(" · ")?status.substring(status.indexOf(" · ")):"";
                    status=q.started(i)?"暂停中":(q.paused(i)?"已暂停":"随队列继续")+suffix;
                }
            }
            String row=(position+1)+".  "+item.title+"\n"+status+(eta.isEmpty()?"":(status.isEmpty()?"":"  ·  ")+eta);
            if(item.eta.percent!=item.displayPercent){
                item.displayPercent=item.eta.percent;changed=true;
            }
            if(position>=rows.size()){rows.add(row);ids.add(i);changed=true;}
            else if(!row.equals(rows.get(position))||ids.get(position)!=i){
                rows.set(position,row);ids.set(position,i);changed=true;
            }
            position++;
        }
        while(rows.size()>position){rows.remove(position);ids.remove(position);changed=true;}
        if(changed)adapter.notifyDataSetChanged();
    }
}
