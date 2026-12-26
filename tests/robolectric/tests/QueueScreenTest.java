package app.hibiki;
import android.graphics.*;
import android.view.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="zh-rCN-w393dp-h852dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class QueueScreenTest {
    @Test @Config(qualifiers="zh-rCN-w1152dp-h768dp-land-xhdpi")
    public void queue()throws Exception{
        Job.reset();Job.cancelled=false;Job.subtitles=false;
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            Job.state=Job.RUN;
            LiveQueue<Job.Item> q=Job.queue=new LiveQueue<>(2);
            String[] names={"东京街头散步 · 上野到浅草.mp4","The Art of Sound Design.mp4","京都四季 · 秋日庭院纪录片.mkv","英语访谈 · 第三集.mp4","北海道冬日旅行.mp4"};
            for(int i=0;i<names.length;i++){
                Job.Item it=new Job.Item(FlowTest.doc("primary:Movies/"+names[i]),FlowTest.tree("primary:Movies"),names[i],false).language(i==0||i==2?0:i%2+1);
                if(i==0)it.detected=1;
                q.append(java.util.Collections.singletonList(it));
            }
            q.pause(4,true);
            java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(2),end=new java.util.concurrent.CountDownLatch(1);
            Thread thread=new Thread(()->q.run(n->2,(item,id)->{
                ready.countDown();try{end.await();}catch(Exception ignored){}
            }));
            thread.start();
            try{
                assertTrue(ready.await(2,java.util.concurrent.TimeUnit.SECONDS));
                q.get(0).status="识别日语 · 32:00 / 50:00";
                q.get(1).status="翻译成中文 · 350 / 600";
                for(int i=0;i<2;i++){
                    Remaining eta=q.get(i).eta;eta.start();
                    eta.update(android.os.SystemClock.elapsedRealtime(),60000,1,i==0?19:8,0);
                }
                for(int i=0;i<5;i++){
                    Remaining eta=q.get(i).eta;
                    eta.duration=new int[]{50,30,20,45,15}[i]*60000L;
                    eta.percent=new int[]{35,80,0,0,0}[i];eta.cost=.5;
                }
                a.refresh();
                View root=a.getWindow().getDecorView();
                int w=root.getWidth(),h=root.getHeight();
                root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                root.layout(0,0,w,h);
                Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(bmp));
                try(OutputStream out=new FileOutputStream("tmp/Queue.png")){assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,out));}
                QueuePanel panel=a.queuePanel;
                int[] columns=new int[5];
                for(int i=0;i<5;i++){
                    android.widget.LinearLayout row=(android.widget.LinearLayout)panel.list.getChildAt(i);
                    assertTrue(row.isLongClickable());
                    android.widget.LinearLayout tools=(android.widget.LinearLayout)row.getChildAt(1);
                    for(int j=1;j<=4;j++){
                        View action=tools.getChildAt(j);
                        assertTrue(action.isLongClickable());
                        if(i==0)columns[j]=action.getLeft();
                        assertEquals(columns[j],action.getLeft());
                    }
                }
                panel.beginDrag(3);
                root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                root.layout(0,0,w,h);
                assertEquals(1,panel.point(panel.list.getChildAt(1).getTop()+25));
                root.draw(new Canvas(bmp));
                try(OutputStream out=new FileOutputStream("tmp/Drag.png")){assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,out));}
                panel.clearDrag();
                q.get(2).result=1;q.markDone(2);q.get(2).status="已保存到源目录";
                q.get(4).status="失败 · 文件暂时不可读";
                a.refresh();
                root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                root.layout(0,0,w,h);
                root.draw(new Canvas(bmp));
                try(OutputStream out=new FileOutputStream("tmp/Actions.png")){assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,out));}
                System.out.println("Screen "+w+" x "+h+" CJK "+a.title.getPaint().hasGlyph("离"));
            }finally{end.countDown();thread.join(2000);Job.reset();}
        }
    }
}
