package app.hibiki;

import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.database.MatrixCursor;
import java.nio.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowContentResolver;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},shadows=ResumeTest.Source.class)
public class ResumeTest {
    Context ctx;
    Uri folder=FlowTest.tree("primary:Movies");
    Job.Item item(String name){return new Job.Item(FlowTest.doc("primary:Movies/"+name),folder,name,false);}
    @Before public void start(){
        ctx=RuntimeEnvironment.getApplication();
        Job.worker=null;Job.reset();Job.cancelled=false;
        ResumeStore db=new ResumeStore(ctx);db.finish();db.close();
    }
    @Test public void newVersionRestoresCommittedUnitsAndRecentPlaylist(){
        ResumeStore db=new ResumeStore(ctx);
        Job.Item first=item("a.mp4").language(1),second=item("b.mp4").language(2);
        db.begin(1,Arrays.asList(first,second));
        db.saveOrder(Arrays.asList(1,0));db.pause(-1,true);db.pause(0,true);
        db.units(0,100000,0,0);
        db.segment(0,800000,0,Collections.emptyList(),false);
        db.units(1,50000,1,2);
        db.cue(1,1,0,new Cue(0,1000,"保存进度"));
        db.close();Job.reset();
        db=new ResumeStore(ctx);
        LiveQueue<Job.Item> restored=new LiveQueue<>(2);
        restored.append(db.items(false));db.restoreControls(restored);
        assertEquals(27,restored.get(0).eta.percent);assertEquals(76,restored.get(1).eta.percent);
        assertTrue(restored.paused());assertTrue(restored.paused(0));
        assertEquals(Arrays.asList(1,0),restored.order());
        first.result=1;second.result=2;
        db.completed(0,first);db.completed(1,second);db.archive();
        assertTrue(db.cues(1,1).isEmpty());db.close();Job.reset();
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            assertNull(shadowOf(ctrl.get()).getNextStartedService());
            assertEquals(Job.SAVED,Job.state);assertEquals(2,Job.queue.done());
            assertEquals(Arrays.asList(1,0),Job.queue.order());
            Job.control(ctx,Job.queue,0,true);
            Job.reset();assertTrue(Job.recover(ctrl.get()));
            assertEquals(1,Job.queue.visible());assertTrue(Job.queue.removed(0));
            Job.control(ctx,Job.queue,1,true);assertFalse(Job.recover(ctrl.get()));
        }finally{Job.reset();}
    }
    @Test public void upgradeFrom126KeepsCheckpointAndOrder(){
        ResumeStore old=new ResumeStore(ctx);
        old.begin(1,Arrays.asList(item("a.mp4").language(2),item("b.mp4").language(1)));
        old.segment(0,1920000,0,Collections.singletonList(new Cue(0,500,"hello")),false);
        old.cue(1,1,0,new Cue(0,500,"已翻译"));
        old.saveOrder(Arrays.asList(1,0));old.pause(1,true);old.close();
        // Reproduce the schema used before the 1.2.7 upgrade.
        try(android.database.sqlite.SQLiteDatabase raw=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(ResumeStore.file(ctx),null)){
            raw.execSQL("DROP TABLE recent");raw.execSQL("DROP TABLE units");
        }
        ResumeStore next=new ResumeStore(ctx);
        LiveQueue<Job.Item> q=new LiveQueue<>(1);
        q.append(next.items(false));next.restoreControls(q);
        assertEquals(1,next.flags());assertEquals(Arrays.asList(1,0),q.order());
        assertEquals(2,q.get(0).language);assertTrue(q.paused(1));
        assertEquals(1920000,next.point(0).samples);
        assertEquals("hello",next.cues(0,0).get(0).text);
        assertEquals("已翻译",next.cues(1,1).get(0).text);
        next.finish();next.close();
    }
    @Test public void journalRestart(){
        ResumeStore db=new ResumeStore(ctx);
        Job.Item a=item("日本語.mp4");
        db.begin(9,Arrays.asList(a,item("two.mp4")));
        db.append(2,Collections.singletonList(item("three.mp4")));
        a.result=1;a.status="已保存";db.completed(0,a);
        db.identify(1,false,"83462:102");
        List<Cue> first=Arrays.asList(new Cue(200,700,"こんにちは"),new Cue(2000,2300,"はい"));
        db.segment(1,1920000,0,first,false);
        try{db.segment(1,3840000,2,Arrays.asList(new Cue(125000,126000,"test"),null),true);fail();}
        catch(NullPointerException expected){}
        db.cue(1,1,0,new Cue(200,700,"你好"));
        db.close();
        db=new ResumeStore(ctx);
        assertEquals(9,db.flags());
        List<Job.Item> items=db.items(false);
        assertEquals(3,items.size());assertEquals(1,items.get(0).result);
        assertEquals("three.mp4",items.get(2).title);
        assertEquals(folder,items.get(2).folder);
        ResumeStore.Point p=db.point(1);
        assertEquals(1920000,p.samples);assertFalse(p.complete);
        assertEquals(Boolean.FALSE,p.english);assertEquals("83462:102",p.stamp);
        assertEquals(2,db.cues(1,0).size());assertEquals("はい",db.cues(1,0).get(1).text);
        assertEquals("你好",db.cues(1,1).get(0).text);assertTrue(db.cues(1,2).isEmpty());
        db.finish();assertEquals(-1,db.flags());assertTrue(db.items(false).isEmpty());db.close();
    }
    @Test public void reopenAndSkipCompleted()throws Exception{
        ResumeStore db=new ResumeStore(ctx);
        Job.Item a=item("one.mp4");
        db.begin(3,Arrays.asList(a,item("two.mp4")));
        a.result=1;a.status="已保存";db.completed(0,a);
        db.close();
        FlowTest.Provider provider=new FlowTest.Provider(){
            public MatrixCursor query(Uri u,String[] p,String s,String[] args,String order){
                MatrixCursor c=new MatrixCursor(p);
                c.addRow(new Object[]{"two.srt","2"});return c;
            }
        };
        provider.attachInfo(ctx,null);
        ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,provider);
        ctx.getSharedPreferences("audio",0).edit().putInt("parallel",2).commit();
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            Intent i=shadowOf(ctrl.get()).getNextStartedService();
            assertNotNull(i);assertTrue(i.getBooleanExtra("restore",false));
            var service=Robolectric.buildService(Job.class).create();
            try{
                service.get().onStartCommand(i,0,1);
                assertNotNull(Job.worker);
                Job.worker.join(5000);shadowOf(Looper.getMainLooper()).idle();
                assertEquals(Job.SAVED,Job.state);
                assertEquals(2,Job.queue.mode());assertEquals(2,Job.queue.size());
                assertEquals(1,Job.queue.get(0).result);assertEquals(2,Job.queue.get(1).result);
                db=new ResumeStore(ctx);assertEquals(-1,db.flags());db.close();
            }finally{service.destroy();}
        }
    }
    @Test public void completedInferenceNeedsNoModels()throws Exception{
        java.io.File input=new java.io.File(ctx.getCacheDir(),"input.mp4");
        java.nio.file.Files.write(input.toPath(),new byte[]{1,2,3});
        FlowTest.Provider provider=new FlowTest.Provider(){
            public ParcelFileDescriptor openFile(Uri uri,String mode)throws java.io.FileNotFoundException{
                return ParcelFileDescriptor.open(input,ParcelFileDescriptor.MODE_READ_ONLY);
            }
        };
        provider.attachInfo(ctx,null);
        ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,provider);
        ResumeStore db=new ResumeStore(ctx);
        Job.Item a=item("one.mp4");
        a=new Job.Item(Uri.fromFile(input),folder,"one.mp4",false);
        db.begin(0,Collections.singletonList(a));
        db.identify(0,false,null);
        db.segment(0,32000,0,Collections.singletonList(new Cue(100,1500,"こんにちは")),true);
        db.cue(0,1,0,new Cue(100,1500,"「你好！」"));
        db.close();
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            Intent request=shadowOf(ctrl.get()).getNextStartedService();
            var service=Robolectric.buildService(Job.class).create();
            try{
                service.get().onStartCommand(request,0,1);
                Thread w=Job.worker;w.join(5000);shadowOf(Looper.getMainLooper()).idle();
                assertTrue(Job.msg,Job.body.contains("\r\n你好\r\n"));
                assertTrue(Job.body.contains("00:00:00,100"));
            }finally{service.destroy();Draft.discard(ctx);}
        }
    }
    @Implements(MediaExtractor.class)
    public static class Source {
        static int start,frames;
        int second;
        @Implementation protected void setDataSource(Context c,Uri u,Map<String,String> m){}
        @Implementation protected int getTrackCount(){return 1;}
        @Implementation protected MediaFormat getTrackFormat(int i){
            MediaFormat f=MediaFormat.createAudioFormat("audio/raw",16000,1);
            f.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);return f;
        }
        @Implementation protected void selectTrack(int i){}
        @Implementation protected long getSampleTime(){return 1000000L*second;}
        @Implementation protected void seekTo(long pos,int mode){second=start=(int)(pos/1000000);}
        @Implementation protected int getSampleTrackIndex(){return second<126?0:-1;}
        @Implementation protected int getSampleFlags(){return 0;}
        @Implementation protected int readSampleData(ByteBuffer buffer,int off){
            frames++;for(int i=0;i<16000;i++)buffer.order(ByteOrder.LITTLE_ENDIAN).putShort((short)(second*100));
            return 32000;
        }
        @Implementation protected boolean advance(){second++;return second<126;}
        @Implementation protected void release(){}
    }
    @Test public void seekDoesNotReplay()throws Exception{
        Source.frames=Source.start=0;
        int[] samples={0};
        AudioDecoder.decode(ctx,item("two.mp4").input,(data,n)->{
            if(samples[0]==0)assertEquals(12000/32768.0,data[0],0.002);
            samples[0]+=n;
        },false,120L*16000+8000);
        assertEquals(117,Source.start);assertEquals(9,Source.frames);
        assertEquals(88000,samples[0]);
    }
}
