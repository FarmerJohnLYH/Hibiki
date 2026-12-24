package app.hibiki;

import android.app.*;
import android.content.*;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.ListView;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},qualifiers="zh-rCN-w360dp-h800dp-port-xhdpi")
public class ConfirmationTest {
    static Uri video(){return Uri.parse("content://review.files/video");}
    static Uri other(){return Uri.parse("content://review.files/other");}
    Application app;
    CountDownLatch gate;
    static class Provider extends FlowTest.Provider {
        CountDownLatch wait;
        volatile boolean onMain;
        @Override public MatrixCursor query(Uri u,String[] p,String s,String[] a,String o){
            onMain=Looper.myLooper()==Looper.getMainLooper();
            if(video().equals(u)&&wait!=null){
                try{wait.await(3,TimeUnit.SECONDS);}catch(InterruptedException ignored){}
            }
            MatrixCursor cur=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
            if(title!=null)cur.addRow(new Object[]{other().equals(u)?"替换.mkv":title});
            return cur;
        }
        @Override public android.os.ParcelFileDescriptor openFile(Uri u,String mode)
            throws java.io.FileNotFoundException{throw new java.io.FileNotFoundException();}
    }
    Provider provider;
    static Provider register(Application app){
        Provider p=new Provider();p.title="海边散步.mp4";p.attachInfo(app,null);
        ShadowContentResolver.registerProviderInternal("review.files",p);return p;
    }
    @Before public void reset(){
        app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("audio",0).edit().clear().commit();
        Job.reset();Job.worker=null;Job.cancelled=false;Draft.discard(app);
        provider=register(app);
    }
    @After public void cleanup(){
        if(gate!=null)gate.countDown();
        Draft.discard(app);Job.reset();app.getSharedPreferences("audio",0).edit().clear().commit();
    }
    static void choose(MainActivity a,Uri u)throws Exception{
        a.onActivityResult(MainActivity.OPEN,Activity.RESULT_OK,new Intent().setData(u));
        FlowTest.awaitFile(a);
    }
    Intent sent(){return shadowOf(app).getNextStartedService();}
    @Test public void previewLanguageRotationAndExactlyOneStart()throws Exception{
        provider.title="夏の海.第01集.mp4";
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();choose(a,video());
            assertFalse(provider.onMain);assertNull(sent());assertNull(Job.file);
            assertEquals("夏の海.第01集.mp4",a.review.file.getText().toString());
            assertEquals("夏の海.第01集.srt",a.review.output.getText().toString());
            assertEquals("日语",a.review.language.getText().toString());
            a.review.languageRow.performClick();
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            ListView list=d.getListView();
            list.performItemClick(list.getAdapter().getView(1,null,list),1,1);
            c.recreate();a=c.get();FlowTest.awaitFile(a);
            assertEquals("英语",a.review.language.getText().toString());assertNull(sent());
            assertEquals(View.VISIBLE,a.review.getVisibility());assertEquals(video(),a.selected);
            provider.title="改名之后.mp4";
            a.review.generate.performClick();a.confirm();
            Intent i=sent();assertNotNull(i);assertNull(sent());
            assertEquals(video(),i.getData());assertTrue(i.getBooleanExtra(Job.ENGLISH,false));
            assertEquals("夏の海.第01集.srt",FilesIO.subtitleName(i.getStringExtra(Job.SOURCE_NAME)));
            assertTrue((i.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0);
            assertEquals(Job.RUN,Job.state);assertNull(a.selected);
        }
    }
    @Test public void cancelReplacementAndBack()throws Exception{
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();choose(a,video());
            a.review.change.performClick();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,shadowOf(a).getNextStartedActivity().getAction());
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_CANCELED,null);
            assertEquals(video(),a.selected);assertEquals("海边散步.srt",a.review.output.getText().toString());
            a.onBackPressed();assertNull(a.selected);assertEquals(View.VISIBLE,a.panel.getVisibility());
            assertFalse(a.isFinishing());assertNull(sent());assertEquals(Job.IDLE,Job.state);
        }
    }
    @Test public void sharedStreamAndClipDoNotAutoStart()throws Exception{
        Intent share=new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM,video());
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class,share).setup()){
            MainActivity a=c.get();FlowTest.awaitFile(a);
            assertEquals(video(),a.selected);assertNull(sent());
            Intent next=new Intent(Intent.ACTION_SEND);
            next.setClipData(ClipData.newRawUri("file",other()));
            a.onNewIntent(next);
            FlowTest.awaitFile(a);assertEquals(other(),a.selected);assertNull(sent());
            assertEquals("替换.srt",a.review.output.getText().toString());
            assertEquals(Job.IDLE,Job.state);
            a.review.generate.performClick();assertEquals(other(),sent().getData());
        }
    }
    @Test public void lateMetadataNeverReplacesNewerSelection()throws Exception{
        provider.wait=gate=new CountDownLatch(1);
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_OK,new Intent().setData(video()));
            a.confirm();assertNull(sent());choose(a,other());
            gate.countDown();shadowOf(Looper.getMainLooper()).idle();
            assertEquals(other(),a.selected);assertEquals("替换.srt",a.review.output.getText().toString());
            assertNull(sent());
        }
    }
    @Test public void missingNameAndDuration()throws Exception{
        assertEquals("24 分 18 秒",ConfirmationView.time(1458000));
        assertEquals("1 小时 0 分 2 秒",ConfirmationView.time(3602000));
        assertEquals("时长未知",ConfirmationView.time(-1));
        provider.title=null;
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();choose(a,video());
            assertEquals("字幕.srt",a.review.output.getText().toString());assertNull(sent());
            a.review.settings.performClick();
            assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }
    @Test public void lateOpenResultCannotDisplaceDraft(){
        Draft.keep(app,"原稿.srt",FlowTest.SAMPLE);
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_OK,new Intent().setData(video()));
            a.onNewIntent(new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,other()));
            assertNull(a.selected);assertEquals("原稿.srt",Job.name);assertEquals(Job.READY,Job.state);
            assertNull(sent());
        }
    }
}
