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
public class Features130Test {
    Context ctx;
    Uri folder=FlowTest.tree("primary:Movies");
    Job.Item item(String name){return new Job.Item(FlowTest.doc("primary:Movies/"+name),folder,name,false);}
    @Before public void before(){
        Job.worker=null;Job.reset();Job.cancelled=false;Job.subtitles=false;
        ctx=RuntimeEnvironment.getApplication();
        ResumeStore db=new ResumeStore(ctx);db.finish();db.close();Draft.discard(ctx);
    }
    @After public void clear(){Job.reset();Job.worker=null;}
    void provider(FlowTest.Provider p){
        p.attachInfo(ctx,null);org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,p);
    }
    @Test public void nestedFolderSkipsOnlySiblingSrt()throws Exception{
        provider(new FlowTest.Provider(){
            public android.database.MatrixCursor query(Uri u,String[] p,String s,String[] args,String order){
                android.database.MatrixCursor rows=new android.database.MatrixCursor(p);
                String id=android.provider.DocumentsContract.getDocumentId(u);
                rows.addRow(new Object[]{"a.mp4",id+"/a.mp4","video/mp4"});
                rows.addRow(new Object[]{"b.mkv",id+"/b.mkv","application/octet-stream"});
                rows.addRow(new Object[]{"notVideo.jpg",id+"/notVideo.jpg","image/jpeg"});
                if(id.equals("primary:Movies")){
                    rows.addRow(new Object[]{"A.SRT",id+"/A.SRT","text/plain"});
                    rows.addRow(new Object[]{"folder",id+"/folder",android.provider.DocumentsContract.Document.MIME_TYPE_DIR});
                }
                return rows;
            }
        });
        FolderVideos batch=FolderVideos.scan(ctx,folder);
        assertEquals(Arrays.asList("b.mkv","a.mp4","b.mkv"),batch.names);
        assertEquals(1,batch.skipped);
        assertEquals("primary:Movies/folder",FilesIO.directoryId(batch.folders.get(2)));
        assertEquals("primary:Movies",FilesIO.directoryId(batch.folders.get(0)));
    }
    @Test public void sharedFilesAppendOnce()throws Exception{
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();FilesIO.remember(a,folder);
            Uri one=item("a.mp4").input,two=item("b.mp4").input;
            Intent single=new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,one);
            a.receive(single);assertEquals(one,a.selected);
            Job.state=Job.RUN;Job.queue=new LiveQueue<>(1);Job.queue.append(Collections.singletonList(item("a.mp4")));
            a.refresh();
            Intent multi=new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,new ArrayList<>(Arrays.asList(one,two)));
            multi.setClipData(ClipData.newRawUri("dup",two));
            a.receive(multi);
            for(int n=0;n<200&&a.appending;n++){shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
            assertEquals(2,Job.queue.size());assertEquals(two,Job.queue.get(1).input);
            Intent clip=new Intent(Intent.ACTION_SEND);clip.setClipData(ClipData.newRawUri("c",item("c.mp4").input));
            a.receive(clip);
            for(int n=0;n<200&&a.appending;n++){shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
            assertEquals(3,Job.queue.size());
        }
    }
    @Test public void retryOneAndKeepOtherCompleted()throws Exception{
        ResumeStore db=new ResumeStore(ctx);
        db.begin(3,Arrays.asList(item("one.mp4"),item("two.mp4")));
        db.segment(0,16000,0,Collections.singletonList(new Cue(1,100,"hello")),false);db.close();
        AtomicBoolean failFirst=new AtomicBoolean(true);
        provider(new FlowTest.Provider(){
            public android.database.MatrixCursor query(Uri u,String[] p,String s,String[] args,String order){
                if(failFirst.getAndSet(false))throw new SecurityException();
                android.database.MatrixCursor rows=new android.database.MatrixCursor(p);
                rows.addRow(new Object[]{"one.srt","1"});rows.addRow(new Object[]{"two.srt","2"});return rows;
            }
        });
        ctx.getSharedPreferences("audio",0).edit().putInt("parallel",1).commit();
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            for(int round=0;round<2;round++){
                Intent i=shadowOf(a).getNextStartedService();assertNotNull(i);
                var svc=Robolectric.buildService(Job.class).create();
                try{
                    svc.get().onStartCommand(i,0,1);Job.worker.join(5000);
                    shadowOf(Looper.getMainLooper()).idle();
                    assertNull(Job.worker);
                }finally{svc.destroy();}
                if(round==0){
                    assertEquals(1,Job.queue.done());assertTrue(Job.queue.paused(0));
                    assertEquals(2,Job.queue.get(1).result);
                    db=new ResumeStore(ctx);assertEquals(16000,db.point(0).samples);assertEquals("hello",db.cues(0,0).get(0).text);
                    assertTrue(db.items(false).get(0).status.startsWith("失败"));db.close();
                    a.refresh();
                    LinearLayout row=(LinearLayout)a.queuePanel.adapter.getView(0,null,a.queuePanel.list);
                    android.widget.Button retry=(android.widget.Button)((LinearLayout)row.getChildAt(1)).getChildAt(1);
                    assertEquals("重试",retry.getText().toString());retry.performClick();
                }
            }
            assertEquals(Job.SAVED,Job.state);assertEquals(2,Job.queue.done());
        }
    }
    @Test public void shiftOnlyChangesTiming()throws Exception{
        String source="1\n00:00:00,100 --> 00:00:01,200\nHello!\n你好！\n\n2\n00:00:59,999 --> 00:01:02,200\nOK\n";
        byte[] data=source.getBytes("UTF-8");
        String early=SrtInput.shift(new java.io.ByteArrayInputStream(data),-500);
        assertTrue(early.contains("00:00:00,000 --> 00:00:00,700\r\nHello!\r\n你好！"));
        String late=SrtInput.shift(new java.io.ByteArrayInputStream(data),1);
        assertTrue(late.contains("00:01:00,000 --> 00:01:02,201"));
        assertFalse(SrtInput.shift(new java.io.ByteArrayInputStream(data),-2000).contains("Hello"));
        try{SrtInput.shift(new java.io.ByteArrayInputStream(data),-70000);fail();}catch(java.io.IOException ok){}
    }
}
