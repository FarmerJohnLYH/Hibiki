package app.hibiki;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.util.*;

final class QueuePanel extends LinearLayout {
    final MainActivity a;
    final TextView count;
    final Button parallel,add;
    final ListView list;
    final ArrayList<String> rows=new ArrayList<>();
    final ArrayList<Integer> ids=new ArrayList<>();
    private LiveQueue<Job.Item> shown;
    private boolean interactive;
    private Button action(String label){
        Button button=a.action(false);
        button.setText(label);button.setTextSize(14);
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
    private int target(){
        for(int i=0;i<list.getChildCount();i++){
            View child=list.getChildAt(i);
            if(finger>child.getBottom()&&i+1<list.getChildCount())continue;
            int pos=list.getFirstVisiblePosition()+i;
            if(pos>=ids.size())break;
            int id=ids.get(pos);
            int y=ids.indexOf(dragged)<pos?child.getBottom():child.getTop();
            int h=id==dragged?0:a.dp(3);
            y=Math.min(list.getHeight()-h,Math.max(0,y));
            line.setBounds(0,y,list.getWidth(),y+h);
            return id;
        }
        return -1;
    }
    private void clearDrag(){
        list.removeCallbacks(scrollDrag);
        list.getOverlay().remove(line);
        dragged=-1;source=null;
    }
    private boolean drag(View v,DragEvent e){
        if(e.getLocalState()!=this||dragged<0)return false;
        switch(e.getAction()){
            case DragEvent.ACTION_DRAG_STARTED:
                line.setBounds(0,0,0,0);list.getOverlay().add(line);return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                finger=e.getY();target();list.removeCallbacks(scrollDrag);list.postOnAnimation(scrollDrag);return true;
            case DragEvent.ACTION_DRAG_EXITED:
                list.removeCallbacks(scrollDrag);line.setBounds(0,0,0,0);return true;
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
                box.addView(label(15,MainActivity.INK));
                LinearLayout tools=new LinearLayout(a);tools.setGravity(Gravity.CENTER_VERTICAL);
                tools.addView(label(13,MainActivity.GREEN),new LayoutParams(0,-2,1));
                tools.addView(action("暂停"),new LayoutParams(a.dp(52),a.dp(48)));
                Button remove=action("移除");remove.setTextColor(MainActivity.MUTED);
                tools.addView(remove,new LayoutParams(a.dp(52),a.dp(48)));
                tools.addView(action("智能识别"),new LayoutParams(-2,a.dp(48)));
                TextView handle=label(25,MainActivity.MUTED);
                handle.setGravity(Gravity.CENTER);handle.setText("☰");
                tools.addView(handle,new LayoutParams(a.dp(48),a.dp(48)));
                box.addView(tools);
                if(a.getResources().getConfiguration().screenWidthDp<600){
                    box.addView(label(13,MainActivity.GREEN),1,new LayoutParams(-1,-2));
                }
            }
            String row=getItem(i);int at=row.lastIndexOf('\n');
            ((TextView)box.getChildAt(0)).setText(row.substring(0,at));
            LinearLayout tools=(LinearLayout)box.getChildAt(box.getChildCount()-1);
            TextView status=(TextView)(box.getChildCount()==3?box.getChildAt(1):tools.getChildAt(0));
            status.setText(row.substring(at+1));
            Button pause=(Button)tools.getChildAt(1),remove=(Button)tools.getChildAt(2);
            int index=ids.get(i);
            LiveQueue<Job.Item> q=shown;
            Job.Item item=q.get(index);
            Button lang=(Button)tools.getChildAt(3);
            String language=MainActivity.LANGUAGES[Math.max(0,item.language)];
            if(item.language==0&&item.detected!=0)language="智能·"+MainActivity.LANGUAGES[item.detected];
            boolean editable=interactive&&!item.saving&&item.result==0;
            lang.setText(language+" ▾");lang.setContentDescription("任务语言 "+language+" "+item.title);
            lang.setVisibility(editable&&!Job.subtitles?VISIBLE:GONE);
            lang.setOnClickListener(v->choose(q,index));
            View handle=tools.getChildAt(4);
            handle.setVisibility(editable&&!q.finished(index)&&ids.size()>1?VISIBLE:GONE);
            handle.setContentDescription("长按拖动排序 "+item.title);
            View rowView=box;
            handle.setOnLongClickListener(v->{
                if(shown!=q||q.finished(index)||q.removed(index))return false;
                dragged=index;source=q;
                if(v.startDragAndDrop(null,new View.DragShadowBuilder(rowView),QueuePanel.this,0))return true;
                clearDrag();return false;
            });
            boolean held=q.paused(index);
            pause.setText(held?"继续":"暂停");
            pause.setContentDescription((held?"继续 ":"暂停 ")+item.title);
            pause.setVisibility(interactive&&!q.finished(index)&&item.result==0&&!item.saving?VISIBLE:GONE);
            pause.setOnClickListener(v->change(q,index,false));
            remove.setEnabled(!item.saving);
            remove.setContentDescription("移除 "+item.title);
            remove.setOnClickListener(v->new android.app.AlertDialog.Builder(a).setTitle("移出队列？")
                .setMessage(item.title+"\n\n移除后会清除该任务的断点，原文件和已保存的字幕会保留。")
                .setNegativeButton("取消",null).setPositiveButton("移除",(d,w)->change(q,index,true)).show());
            return box;
        }
    };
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
        list=new ListView(a);list.setOnDragListener(this::drag);list.setAdapter(adapter);list.setDividerHeight(1);
        addView(list,new LayoutParams(-1,0,1));
        add=a.action(true);add.setOnClickListener(v->a.pick(MainActivity.MORE));addView(add);
        setVisibility(GONE);
    }
    void render(boolean visible){
        LiveQueue<Job.Item> q=Job.queue;
        if(q==null||!visible||q.visible()==0){setVisibility(GONE);return;}
        setVisibility(VISIBLE);
        boolean running=Job.state==Job.RUN;
        List<Integer> order=q.order();
        int n=q.active();
        count.setText("队列  "+q.done()+" / "+q.visible());
        parallel.setText((q.mode()==0?"智能 · ":"")+"并行 "+(n>q.limit()?n+" → "+q.limit():n+"/"+q.limit())+(running?" ▾":""));
        parallel.setEnabled(running&&!Job.cancelled);
        add.setVisibility(running?VISIBLE:GONE);
        add.setEnabled(!Job.cancelled&&!a.appending);
        add.setText(a.appending?"正在添加…":Job.subtitles?"＋ 添加 SRT":"＋ 添加视频");
        boolean changed=shown!=q||interactive!=running||rows.size()!=q.visible();
        shown=q;interactive=running;
        if(changed){rows.clear();ids.clear();}
        int position=0;
        for(int i:order){
            if(q.removed(i))continue;
            Job.Item item=q.get(i);
            boolean held=q.paused(i)||q.paused();
            String eta=held?"":item.eta.label(android.os.SystemClock.elapsedRealtime());
            String status=item.status;
            if(!q.finished(i)&&!item.saving&&item.result==0){
                if(held){
                    String suffix=status.startsWith("等待")&&status.contains(" · ")?status.substring(status.indexOf(" · ")):"";
                    status=q.started(i)?"暂停中":(q.paused(i)?"已暂停":"随队列继续")+suffix;
                }
            }
            String row=(position+1)+".  "+item.title+"\n"+status+(eta.isEmpty()?"":"  ·  "+eta);
            if(position>=rows.size()){rows.add(row);ids.add(i);changed=true;}
            else if(!row.equals(rows.get(position))||ids.get(position)!=i){
                rows.set(position,row);ids.set(position,i);changed=true;
            }
            position++;
        }
        if(changed)adapter.notifyDataSetChanged();
    }
}
