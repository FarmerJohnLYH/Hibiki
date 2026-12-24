package app.hibiki;
import android.app.*;
import android.os.*;
import android.view.*;
import android.net.Uri;
import android.content.*;
import android.database.*;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35}, qualifiers="zh-rCN-w360dp-h800dp-port-xhdpi")
public class FlowTest {
    Context ctx;
    static final String AUTH="com.android.externalstorage.documents";
    static final String SAMPLE="1\r\n00:00:00,070 --> 00:00:03,900\r\n中文 电影 🎧\r\n\r\n";
    static Uri doc(String id){return DocumentsContract.buildDocumentUri(AUTH,id);}
    static Uri tree(String id){return DocumentsContract.buildTreeDocumentUri(AUTH,id);}
    @Before public void clear(){
        ctx=RuntimeEnvironment.getApplication();
        Job.reset();Job.worker=null;Job.cancelled=false;Draft.discard(ctx);
    }
    static void awaitFile(MainActivity a) throws Exception {
        for(int i=0;i<200;i++){
            shadowOf(Looper.getMainLooper()).idle();
            if(a.review!=null&&a.review.generate.isEnabled())return;
            Thread.sleep(10);
        }
        fail("File name unavailable");
    }
    @Test public void selectedLanguagePersistsAndTravelsWithTask()throws Exception{
        ctx.getSharedPreferences("audio",Context.MODE_PRIVATE).edit().clear().commit();
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            assertTrue(a.description.getText().toString().startsWith("日语"));
            a.description.performClick();
            AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            android.widget.ListView list=dialog.getListView();
            list.performItemClick(list.getAdapter().getView(1,null,list),1,1);
            assertTrue(a.english);
            ctrl.recreate();a=ctrl.get();
            assertTrue(a.english);assertTrue(a.description.getText().toString().startsWith("英语"));
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_OK,new Intent().setData(Uri.parse("content://test.hibiki/en")));
            assertEquals(Job.IDLE,Job.state);
            assertNull(shadowOf((Application)a.getApplication()).getNextStartedService());
            awaitFile(a);
            assertEquals("英语",a.review.language.getText().toString());
            a.review.generate.performClick();
            Intent job=shadowOf((Application)a.getApplication()).getNextStartedService();
            assertTrue(job.getBooleanExtra(Job.ENGLISH,false));
            assertFalse(a.description.isClickable());
        } finally {
            ctx.getSharedPreferences("audio",Context.MODE_PRIVATE).edit().clear().commit();
            Job.reset();
        }
    }
    @Test public void stateMachineAndPicker(){
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            assertEquals("离线视频字幕",a.title.getText().toString());
            assertNull(shadowOf(a).getNextStartedActivity());
            a.primary.performClick();
            Intent picker=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,picker.getAction());
            assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_CANCELED,null);
            assertEquals(Job.IDLE,Job.state);
            Job.name="测试.srt"; Job.msg="识别";Job.state=Job.RUN;Job.progress=-1;a.refresh();
            assertEquals("生成字幕中",a.title.getText().toString());
            assertEquals(View.VISIBLE,a.bar.getVisibility());
            assertTrue(a.bar.isIndeterminate());
            Job.progress=61;a.refresh();assertEquals(61,a.bar.getProgress());
            a.primary.performClick(); assertTrue(Job.cancelled);assertFalse(a.primary.isEnabled());
            Job.state=Job.ERROR;Job.msg="无法识别";a.refresh();
            assertTrue(a.primary.isEnabled());assertEquals(Job.msg,a.hint.getText().toString());
            Job.state=Job.READY;Job.file=doc("primary:Movies/测试.mp4");Job.body=SAMPLE;a.refresh();
            assertEquals("字幕已生成",a.title.getText().toString());
            assertEquals(View.VISIBLE,a.secondary.getVisibility());
            a.primary.performClick(); Intent folder=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE,folder.getAction());
            assertEquals(doc("primary:Movies"),(Uri)folder.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI));
            a.secondary.performClick(); Intent save=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT,save.getAction());
            assertEquals("测试.srt",save.getStringExtra(Intent.EXTRA_TITLE));
            Job.state=Job.WRITING;a.refresh();assertEquals(View.GONE,a.primary.getVisibility());
            assertEquals(View.GONE,a.secondary.getVisibility());
            Job.state=Job.SAVED;a.refresh();assertEquals("字幕已保存",a.title.getText().toString());
            assertEquals("另存一份",a.secondary.getText().toString());
        }
    }
    @Test public void validSharingAndBusyState(){
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            assertFalse(a.valid(null));
            assertFalse(a.valid(Uri.parse("file:///sdcard/1.mp4")));
            assertFalse(a.valid(Uri.parse("https://example.org/1.mp4")));
            assertTrue(a.valid(doc("primary:Movies/a.mp4")));
            a.receive(new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,Uri.parse("file:///1.mp4")));
            assertEquals(Job.IDLE,Job.state);
            Job.state=Job.READY;Job.body=SAMPLE;
            a.receive(new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,doc("primary:Movies/a.mp4")));
            assertEquals(Job.READY,Job.state); assertEquals(SAMPLE,Job.body);
        }
    }
    @Test public void parentFolder(){
        Uri f=doc("primary:Movies/字幕 2026/あ.mp4");
        assertEquals("primary:Movies/字幕 2026",FilesIO.parent(f));
        assertTrue(FilesIO.sameParent(f,tree("primary:Movies/字幕 2026")));
        assertFalse(FilesIO.sameParent(f,tree("primary:Movies")));
        assertFalse(FilesIO.sameParent(f,DocumentsContract.buildTreeDocumentUri("other.provider","primary:Movies/字幕 2026")));
        assertFalse(FilesIO.sameParent(null,tree("primary:Movies")));
        assertNull(FilesIO.suggested(Uri.parse("content://media/video/123")));
    }
    @Test public void draftRoundTripAndRecreate(){
        Draft.keep(ctx,"测试 🎧.srt",SAMPLE);
        assertTrue(new File(ctx.getNoBackupFilesDir(),"pending.srt").exists());
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            assertEquals(Job.READY,Job.state);
            assertEquals("测试 🎧.srt",Job.name);assertEquals(SAMPLE,Job.body);
            assertEquals("字幕已生成",a.title.getText().toString());
            assertTrue(a.hint.getText().toString().contains("还没保存"));
            Job.state=Job.RUN;Job.body="busy";Draft.restore(ctx);
            assertEquals("busy",Job.body);
            Job.reset();Draft.discard(ctx);Draft.restore(ctx);assertEquals(Job.IDLE,Job.state);
            assertFalse(new File(ctx.getNoBackupFilesDir(),"pending.srt").exists());
        }
    }
    @Test public void draftIncompleteAndReplaced()throws Exception{
        File f=new File(ctx.getNoBackupFilesDir(),"pending.srt");
        Files.write(f.toPath(),new byte[]{0,0,0});
        Draft.restore(ctx); assertEquals(Job.IDLE,Job.state);
        Draft.keep(ctx,"first.srt",SAMPLE);Draft.keep(ctx,"second.srt",SAMPLE+SAMPLE);
        Draft.restore(ctx); assertEquals("second.srt",Job.name);assertEquals(SAMPLE+SAMPLE,Job.body);
        Job.reset();Draft.keep(ctx,"wrong.mp4",SAMPLE);Draft.restore(ctx); assertEquals(Job.IDLE,Job.state);
    }
    static class Provider extends ContentProvider {
        String title;
        File target;
        public boolean onCreate(){return true;}
        public String getType(Uri u){return "video/mp4";}
        public MatrixCursor query(Uri u,String[] p,String s,String[] a,String o){
            MatrixCursor m =new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
            if(title!=null)m.addRow(new Object[]{title});
            return m;
        }
        public int update(Uri u, ContentValues v,String s,String[] a){return 0;}
        public int delete(Uri u,String s,String[] a){return 0;}
        public Uri insert(Uri u,ContentValues v){return null;}
        public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
            return ParcelFileDescriptor.open(target,ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE);
        }
    }
    @Test public void pathsAndExistingFile()throws Exception{
        Provider p=new Provider();p.attachInfo(ctx,null);
        ShadowContentResolver.registerProviderInternal(AUTH,p);
        Uri f=doc("primary:Movies/name.mp4");
        p.title="映画.第01集.mp4";assertEquals("映画.第01集.srt",FilesIO.name(ctx,f));
        p.title="a/b\\c\t.mkv";assertEquals("a_b_c_.srt",FilesIO.name(ctx,f));
        p.title=null;assertEquals("字幕.srt",FilesIO.name(ctx,f));
        p.title="name.SRT";try{FilesIO.saveIn(ctx,tree("primary:Movies"),"name.srt",SAMPLE);fail("replaced file");}
        catch(FilesIO.Exists expected){}
    }
    @Test public void badWriteKeepsDraft()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            Job.state=Job.READY;Job.body=SAMPLE;Job.name="temp.srt";
            Draft.keep(ctx,Job.name,Job.body);
            a.onActivityResult(MainActivity.SAVE,Activity.RESULT_OK,new Intent().setData(Uri.parse("content://missing.provider/none")));
            for(int k=0;k<200&&Job.state==Job.WRITING;k++)Thread.sleep(10);
            assertEquals(Job.msg,Job.READY,Job.state);
            assertTrue(new File(ctx.getNoBackupFilesDir(),"pending.srt").exists());
        }
    }
    @Test public void saveToContentUri()throws Exception{
        File out=new File(ctx.getCacheDir(),"temp.srt");
        shadowOf(ctx.getContentResolver()).registerOutputStream(doc("primary:Movies/temp.srt"),new FileOutputStream(out));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            Job.state=Job.READY;Job.body=SAMPLE;Job.name="temp.srt";
            Draft.keep(ctx,Job.name,Job.body);
            a.onActivityResult(MainActivity.SAVE,Activity.RESULT_OK,new Intent().setData(doc("primary:Movies/temp.srt")));
            for(int k=0;k<200&&Job.state==Job.WRITING;k++)Thread.sleep(10);
            assertEquals(Job.msg,Job.SAVED,Job.state);
            assertArrayEquals(SAMPLE.getBytes(StandardCharsets.UTF_8),Files.readAllBytes(out.toPath()));
            assertFalse(new File(ctx.getNoBackupFilesDir(),"pending.srt").exists());
        }
    }
}
