package app.hibiki;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},qualifiers="zh-rCN-w1100dp-h700dp-land-xhdpi")
public class PauseControlsTest {
    Context ctx;
    Uri folder=FlowTest.tree("primary:Movies");
    Job.Item item(String title){return new Job.Item(FlowTest.doc("primary:Movies/"+title),folder,title,false);}
    @Before public void init(){
        ctx=RuntimeEnvironment.getApplication();Job.worker=null;Job.reset();Job.cancelled=false;
        ResumeStore db=new ResumeStore(ctx);db.finish();db.close();Draft.discard(ctx);
    }
    @Test public void pauseSurvivesReopenAndRemovalKeepsOtherCheckpoints(){
        ResumeStore db=new ResumeStore(ctx);
        db.begin(1,Arrays.asList(item("one.mp4"),item("two.mp4"),item("three.mp4")));
        db.pause(-1,true);db.pause(0,true);
        db.cue(1,1,0,new Cue(0,100,"remove"));
        db.cue(2,1,0,new Cue(0,100,"keep"));
        db.remove(1);db.close();
        db=new ResumeStore(ctx);
        LiveQueue<Job.Item> q=new LiveQueue<>(2);
        q.append(db.items(false));db.restoreControls(q);
        assertTrue(q.paused());assertTrue(q.paused(0));assertTrue(q.removed(1));
        assertEquals(2,q.visible());assertEquals(2,q.ordinal(2));
        assertTrue(db.cues(1,1).isEmpty());assertEquals("keep",db.cues(2,1).get(0).text);
        db.finish();db.close();
    }
    @Test public void priorityAndLanguageSurviveRestart(){
        ResumeStore db=new ResumeStore(ctx);
        db.begin(1,Arrays.asList(item("a.mp4").language(0),item("b.mp4").language(2)));
        db.saveOrder(Arrays.asList(1,0));db.pause(1,true);
        db.append(2,Collections.singletonList(item("c.mp4").language(1)));
        db.identify(0,true,"stamp");
        db.cue(1,1,0,new Cue(0,200,"keep"));
        db.changeLanguage(0,1);
        db.segment(0,32000,0,Collections.singletonList(new Cue(0,200,"stale")),true);
        db.close();db=new ResumeStore(ctx);
        LiveQueue<Job.Item> q=new LiveQueue<>(1);
        q.append(db.items(false));db.restoreControls(q);
        assertEquals(Arrays.asList(1,0,2),q.order());
        assertEquals(1,q.ordinal(1));assertTrue(q.paused(1));
        assertEquals(1,q.get(0).language);assertEquals(2,q.get(1).language);assertEquals(1,q.get(2).language);
        db.prepareLanguage(0);
        assertTrue(db.cues(0,0).isEmpty());assertNull(db.point(0).english);
        assertFalse(db.point(0).complete);assertEquals(0,db.point(0).samples);
        assertEquals("keep",db.cues(1,1).get(0).text);
        db.cue(0,0,0,new Cue(0,200,"new"));db.prepareLanguage(0);
        assertEquals("new",db.cues(0,0).get(0).text);
        db.finish();db.close();
    }
    @Test public void removedFailureDoesNotReturn(){
        Job.queue=new LiveQueue<>(1);Job.state=Job.SAVED;
        Job.queue.append(Arrays.asList(item("failed.mp4"),item("saved.mp4")));
        ResumeStore db=new ResumeStore(ctx);
        db.begin(0,Job.queue.snapshot());
        db.cue(0,1,0,new Cue(0,120,"translated"));
        assertTrue(db.position(0).contains("1 条已译"));
        db.close();
        Job.control(ctx,Job.queue,0,true);
        db=new ResumeStore(ctx);
        LiveQueue<Job.Item> next=new LiveQueue<>(1);
        next.append(db.items(false));db.restoreControls(next);
        assertTrue(next.removed(0));assertTrue(db.cues(0,1).isEmpty());
        db.close();Job.control(ctx,Job.queue,1,true);
        db=new ResumeStore(ctx);assertEquals(-1,db.flags());db.close();
        assertEquals(Job.IDLE,Job.state);
    }
    @Test public void buttonsAndRecycledRows(){
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();Job.state=Job.RUN;
            Job.queue=new LiveQueue<>(2);
            Job.queue.append(Arrays.asList(item("one.mp4"),item("two.mp4"),item("three.mp4")));
            a.refresh();
            QueuePanel p=a.queuePanel;
            LinearLayout row=(LinearLayout)p.adapter.getView(1,null,p.list);
            LinearLayout tools=(LinearLayout)row.getChildAt(1);
            assertTrue(tools.getChildAt(4).isLongClickable());
            Job.move(Job.queue,1,0);a.refresh();
            assertEquals(Arrays.asList(1,0,2),p.ids);
            assertTrue(Job.changeLanguage(a,Job.queue,1,2));assertEquals(2,Job.queue.get(1).language);
            Job.move(Job.queue,1,0);a.refresh();
            tools.getChildAt(1).performClick();
            assertTrue(Job.queue.paused(1));
            assertEquals("暂停队列",a.primary.getText().toString());
            a.primary.performClick();assertTrue(Job.queue.paused());
            assertEquals("继续队列",a.primary.getText().toString());
            a.primary.performClick();assertFalse(Job.queue.paused());assertTrue(Job.queue.paused(1));
            p.adapter.getView(1,row,p.list);
            assertEquals("继续",((Button)tools.getChildAt(1)).getText().toString());
            tools.getChildAt(1).performClick();assertFalse(Job.queue.paused(1));
            p.adapter.getView(0,row,p.list);
            tools.getChildAt(2).performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(Job.queue.removed(0));assertEquals(2,p.rows.size());
            assertTrue(p.rows.get(0).contains("two.mp4"));
            p.adapter.getView(0,row,p.list);tools.getChildAt(1).performClick();
            assertTrue(Job.queue.paused(1));
        }finally{Job.reset();}
    }
    @Test public void pausedServiceReleasesAndResumes()throws Exception{
        ResumeStore db=new ResumeStore(ctx);
        db.begin(3,Collections.singletonList(item("one.mp4")));db.pause(-1,true);db.close();
        FlowTest.Provider provider=new FlowTest.Provider(){
            public android.database.MatrixCursor query(Uri u,String[] p,String s,String[] args,String order){
                android.database.MatrixCursor cursor=new android.database.MatrixCursor(p);
                cursor.addRow(new Object[]{"one.srt","1"});return cursor;
            }
        };
        provider.attachInfo(ctx,null);ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,provider);
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            for(int i=0;i<2;i++){
                Intent intent=shadowOf(a).getNextStartedService();assertNotNull(intent);
                var svc=Robolectric.buildService(Job.class).create();
                try{
                    svc.get().onStartCommand(intent,0,1);
                    Job.worker.join(4000);shadowOf(Looper.getMainLooper()).idle();
                    assertNull(Job.worker);assertTrue(shadowOf(svc.get()).isStoppedBySelf());
                }finally{svc.destroy();}
                if(i==0){
                    assertTrue(Job.queue.paused());assertEquals(0,Job.queue.done());
                    a.refresh();a.primary.performClick();
                }
            }
            assertEquals(Job.SAVED,Job.state);assertEquals(2,Job.queue.get(0).result);
        }
    }
}
