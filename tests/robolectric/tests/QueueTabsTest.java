package app.hibiki;
import android.app.AlertDialog;
import android.view.View;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},qualifiers="zh-rCN-w1100dp-h700dp-land-xhdpi")
public class QueueTabsTest {
    Job.Item item(int id){
        String s=id+".mp4";
        return new Job.Item(FlowTest.doc("primary:Movies/"+s),FlowTest.tree("primary:Movies"),s,false);
    }
    @Before public void start(){Job.reset();Job.worker=null;Job.cancelled=false;}
    @After public void end(){Job.reset();}
    @Test public void tabsAndSnapshot(){
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            LiveQueue<Job.Item> q=Job.queue=new LiveQueue<>(2);
            Job.state=Job.RUN;
            for(int i=0;i<6;i++)q.append(Collections.singletonList(item(i)));
            for(int i:new int[]{0,2}){q.get(i).result=i==0?1:2;q.get(i).sequence=i;q.markDone(i);}
            for(int i:new int[]{1,3}){q.get(i).status="失败 · 测试";q.pause(i,true);}
            q.pause(4,true);q.pause(true);
            a.refresh();QueuePanel p=a.queuePanel;
            assertEquals(Arrays.asList(1,3,4,5),p.ids);
            p.retryAll.performClick();
            assertFalse(q.paused(1));assertFalse(q.paused(3));assertTrue(q.paused(4));assertTrue(q.paused());
            assertEquals(View.GONE,p.retryAll.getVisibility());
            p.doneTab.performClick();assertEquals(Arrays.asList(2,0),p.ids);
            p.clearAll.performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(6,q.visible());
            p.clearAll.performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(4,q.visible());assertTrue(p.ids.isEmpty());
            p.activeTab.performClick();p.clearAll.performClick();
            q.get(1).result=1;q.markDone(1);q.get(3).saving=true;q.append(Collections.singletonList(item(6)));
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList(3,6),p.ids);assertFalse(q.removed(1));assertEquals(3,q.visible());
        }
    }
    @Test public void pendingExportAfterRestart()throws Exception{
        var ctx=RuntimeEnvironment.getApplication();
        ResumeStore db=new ResumeStore(ctx);
        db.begin(0,Collections.singletonList(item(0)));
        db.failed(0,"失败 · 保存");db.close();
        Draft.keep(ctx,"0.srt","example");
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            var loop=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
            var service=Robolectric.buildService(Job.class).create();
            service.get().onStartCommand(org.robolectric.Shadows.shadowOf(a).getNextStartedService(),0,1);
            Job.worker.join(3000);loop.idle();service.destroy();a.refresh();
            assertTrue(Job.pendingSave());
            assertEquals(View.VISIBLE,a.queuePanel.retryAll.getVisibility());
            java.io.File copy=new java.io.File(a.getCacheDir(),"copy.srt");
            Job.saveCopy(a,android.net.Uri.fromFile(copy));
            for(int i=0;i<100&&Job.state==Job.WRITING;i++){Thread.sleep(10);loop.idle();}
            assertEquals("example",new String(java.nio.file.Files.readAllBytes(copy.toPath()),"UTF-8"));
            assertTrue(Job.queue.finished(0));
            service=Robolectric.buildService(Job.class).create();
            service.get().onStartCommand(org.robolectric.Shadows.shadowOf(a).getNextStartedService(),0,2);
            Job.worker.join(3000);loop.idle();service.destroy();a.refresh();
            assertEquals(Job.SAVED,Job.state);
            assertEquals(Collections.singletonList(0),a.queuePanel.ids);
            assertEquals(1,Job.bulk(a,Job.queue,a.queuePanel.ids,true,false));
            assertTrue(copy.exists());assertEquals(Job.IDLE,Job.state);
        }
    }
    @Test public void journal(){
        var ctx=RuntimeEnvironment.getApplication();
        ResumeStore db=new ResumeStore(ctx);
        Job.Item first=item(0);db.begin(0,Arrays.asList(first,item(1),item(2)));
        first.sequence=99;first.result=1;db.completed(0,first);
        db.segment(1,16000,0,Collections.singletonList(new Cue(0,500,"test")),false);
        db.failed(1,"失败");db.pause(2,true);db.bulk(Collections.singletonList(1),true);db.close();
        db=new ResumeStore(ctx);
        LiveQueue<Job.Item> q=new LiveQueue<>(1);q.append(db.items(false));db.restoreControls(q);
        assertEquals(99,q.get(0).sequence);assertTrue(q.finished(0));
        assertFalse(q.paused(1));assertTrue(q.paused(2));assertEquals(16000,db.point(1).samples);
        db.bulk(Arrays.asList(1,2),false);db.archive();db.close();
        db=new ResumeStore(ctx);assertEquals(1,db.items(false).get(0).result);
        assertEquals(3,db.items(false).get(1).result);assertTrue(db.cues(1,0).isEmpty());
        db.finish();db.close();
    }
}
