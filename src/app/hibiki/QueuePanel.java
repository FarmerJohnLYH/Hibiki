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
                box.addView(tools);
            }
            String row=getItem(i);int at=row.lastIndexOf('\n');
            ((TextView)box.getChildAt(0)).setText(row.substring(0,at));
            LinearLayout tools=(LinearLayout)box.getChildAt(1);
            ((TextView)tools.getChildAt(0)).setText(row.substring(at+1));
            Button pause=(Button)tools.getChildAt(1),remove=(Button)tools.getChildAt(2);
            int index=ids.get(i);
            LiveQueue<Job.Item> q=shown;
            Job.Item item=q.get(index);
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
        list=new ListView(a);list.setAdapter(adapter);list.setDividerHeight(1);
        addView(list,new LayoutParams(-1,0,1));
        add=a.action(true);add.setOnClickListener(v->a.pick(MainActivity.MORE));addView(add);
        setVisibility(GONE);
    }
    void render(boolean visible){
        LiveQueue<Job.Item> q=Job.queue;
        if(q==null||!visible||q.visible()==0){setVisibility(GONE);return;}
        setVisibility(VISIBLE);
        boolean running=Job.state==Job.RUN;
        List<Job.Item> items=q.snapshot();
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
        for(int i=0;i<items.size();i++){
            if(q.removed(i))continue;
            Job.Item item=items.get(i);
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
