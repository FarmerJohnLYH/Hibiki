package app.hibiki;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},qualifiers="zh-rCN-w1100dp-h700dp-land-xhdpi")
public class LiveQueueTest {
    @Before public void init(){Job.reset();Job.worker=null;Job.cancelled=false;}
    @After public void clear(){Job.reset();Job.worker=null;}
    @Test public void priorityPreemptsAtCheckpoint()throws Exception{
        LiveQueue<Integer> q=new LiveQueue<>(2);
        q.append(Arrays.asList(0,1,2,3));
        q.pause(2,true);
        CountDownLatch first=new CountDownLatch(2),moved=new CountDownLatch(1),top=new CountDownLatch(1);
        List<Integer> done=Collections.synchronizedList(new ArrayList<>());
        Thread runner=new Thread(()->q.run(n->2,(value,id)->{
            try{
                first.countDown();moved.await();
                if(id==0)top.await();
                q.checkpoint();
                done.add(id);
                if(id==3)top.countDown();
            }catch(InterruptedException ignored){}
        }));
        runner.start();
        try{
            assertTrue(first.await(3,TimeUnit.SECONDS));
            q.reorder(Arrays.asList(2,3,0,1));
            moved.countDown();
            runner.join(3000);
            assertFalse(runner.isAlive());assertEquals(3,done.size());
            assertEquals(Integer.valueOf(3),done.get(0));assertTrue(q.paused(2));
            assertTrue(done.containsAll(Arrays.asList(0,1)));
        }finally{q.stop();top.countDown();moved.countDown();}
    }
    @Test public void tabletPickerAndGrant()throws Exception{
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            Uri folder=FlowTest.tree("primary:Movies");
            FilesIO.remember(a,folder);
            Job.state=Job.RUN;
            Job.queue=new LiveQueue<>(0);
            Job.queue.append(Collections.singletonList(new Job.Item(FlowTest.doc("primary:Movies/one.mp4"),folder,"one.mp4",false)));
            a.refresh();
            QueuePanel panel=a.queuePanel;
            assertEquals(View.VISIBLE,panel.getVisibility());
            assertEquals(LinearLayout.HORIZONTAL,((LinearLayout)panel.getParent()).getOrientation());
            assertEquals(1,panel.rows.size());
            panel.parallel.performClick();
            AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            d.getListView().performItemClick(null,4,4);
            assertEquals(4,Job.queue.mode());
            assertEquals(0,a.defaultLanguage());
            a.defaultDialog();
            org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView().performItemClick(null,1,1);
            assertEquals(1,a.defaultLanguage());
            assertEquals(-1,Job.queue.get(0).language);
            panel.add.performClick();
            Intent picker=shadowOf(a).getNextStartedActivityForResult().intent;
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,picker.getAction());
            assertTrue(picker.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,false));
            ClipData c=ClipData.newRawUri("second",FlowTest.doc("primary:Movies/two.mp4"));
            c.addItem(new ClipData.Item(FlowTest.doc("primary:Movies/three.mp4")));
            Intent intent=new Intent();intent.setClipData(c);
            a.onActivityResult(MainActivity.MORE,Activity.RESULT_OK,intent);
            for(int i=0;i<150&&a.appending;i++){
                shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);
            }
            assertFalse(a.appending);
            assertEquals(3,Job.queue.size());
            assertEquals(1,Job.queue.get(1).language);
            assertEquals(1,Job.queue.get(2).language);
            assertEquals("two.mp4",Job.queue.get(1).title);
            assertEquals("three.mp4",Job.queue.get(2).title);
            assertEquals(3,panel.rows.size());
            assertEquals(0,Job.append(Collections.singletonList(Job.queue.get(1))));
        }
    }
    @Test @Config(sdk=35,qualifiers="zh-rCN-w360dp-h800dp-port-xhdpi")
    public void phone(){
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            assertEquals(LinearLayout.VERTICAL,((LinearLayout)a.queuePanel.getParent()).getOrientation());
            assertEquals(View.GONE,a.queuePanel.getVisibility());
        }
    }
    @Test public void appendWhileServiceIsReading()throws Exception{
        CountDownLatch gate=new CountDownLatch(1),opened=new CountDownLatch(2);
        FlowTest.Provider provider=new FlowTest.Provider(){
            public android.database.MatrixCursor query(Uri u,String[] p,String s,String[] args,String order){
                opened.countDown();
                try{gate.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}
                android.database.MatrixCursor cursor=new android.database.MatrixCursor(p);
                cursor.addRow(new Object[]{"one.srt","1"});
                cursor.addRow(new Object[]{"two.srt","2"});
                return cursor;
            }
        };
        provider.attachInfo(RuntimeEnvironment.getApplication(),null);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,provider);
        Uri folder=FlowTest.tree("primary:Movies"),first=FlowTest.doc("primary:Movies/one.mp4");
        Intent request=new Intent().setData(first).putExtra("lanes",1);
        request.setClipData(ClipData.newRawUri("video",first));
        request.putParcelableArrayListExtra("folders",new ArrayList<>(Collections.singletonList(folder)));
        request.putStringArrayListExtra("titles",new ArrayList<>(Collections.singletonList("one.mp4")));
        var ctrl=Robolectric.buildService(Job.class).create();
        try{
            Job.state=Job.RUN;ctrl.get().onStartCommand(request,0,1);
            Thread worker=Job.worker;
            for(int n=0;n<100&&opened.getCount()==2;n++)Thread.sleep(10);
            assertEquals(1,opened.getCount());
            assertEquals(1,Job.append(Collections.singletonList(new Job.Item(FlowTest.doc("primary:Movies/two.mp4"),folder,"two.mp4",false))));
            Job.queue.setMode(2);
            assertTrue(opened.await(3,TimeUnit.SECONDS));
            assertEquals(2,Job.queue.active());
            gate.countDown();worker.join(4000);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Job.SAVED,Job.state);
            assertEquals(2,Job.queue.done());
            assertTrue(Job.name.contains("跳过 2"));
        }finally{gate.countDown();ctrl.destroy();}
    }
}
