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
    final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return rows.size();}
        public String getItem(int i){return rows.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout box=(LinearLayout)recycled;
            if(box==null){
                box=new LinearLayout(a);box.setOrientation(VERTICAL);
                box.setPadding(0,a.dp(11),0,a.dp(11));
                box.addView(label(15,MainActivity.INK));box.addView(label(13,MainActivity.GREEN));
            }
            String row=getItem(i);int at=row.lastIndexOf('\n');
            ((TextView)box.getChildAt(0)).setText(row.substring(0,at));
            ((TextView)box.getChildAt(1)).setText(row.substring(at+1));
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
        if(q==null||!visible){setVisibility(GONE);return;}
        setVisibility(VISIBLE);
        boolean running=Job.state==Job.RUN;
        List<Job.Item> items=q.snapshot();
        int n=q.active();
        count.setText("队列  "+q.done()+" / "+items.size());
        parallel.setText((q.mode()==0?"智能 · ":"")+"并行 "+(n>q.limit()?n+" → "+q.limit():n+"/"+q.limit())+(running?" ▾":""));
        parallel.setEnabled(running&&!Job.cancelled);
        add.setVisibility(running?VISIBLE:GONE);
        add.setEnabled(!Job.cancelled&&!a.appending);
        add.setText(a.appending?"正在添加…":Job.subtitles?"＋ 添加 SRT":"＋ 添加视频");
        boolean changed=rows.size()!=items.size();
        if(changed)rows.clear();
        for(int i=0;i<items.size();i++){
            Job.Item item=items.get(i);
            String eta=item.eta.label(android.os.SystemClock.elapsedRealtime());
            String row=(i+1)+".  "+item.title+"\n"+item.status+(eta.isEmpty()?"":"  ·  "+eta);
            if(i>=rows.size())rows.add(row);
            else if(!row.equals(rows.get(i))){rows.set(i,row);changed=true;}
        }
        if(changed)adapter.notifyDataSetChanged();
    }
}
