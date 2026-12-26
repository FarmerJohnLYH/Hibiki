package app.hibiki;

import android.app.Service;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

/** Runs the real Job service's onStartCommand, worker, completion post and onDestroy. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35}, shadows=JobServiceTest.Extractor.class)
public class JobServiceTest {
    @Implements(MediaExtractor.class)
    public static class Extractor {
        static CountDownLatch opened,gate;
        static boolean denied, released;
        static byte[] data;
        static void prepare(byte[] pcm) {
            opened=new CountDownLatch(1);gate=new CountDownLatch(1);denied=released=false;data=pcm;
        }
        boolean consumed;
        @Implementation protected void setDataSource(Context c,Uri u,Map<String,String> headers){
            opened.countDown();
            try { if(!gate.await(30,TimeUnit.SECONDS)) throw new IllegalStateException("test gate"); }
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            if(denied)throw new SecurityException("read grant missing");
        }
        @Implementation protected int getTrackCount(){return 1;}
        @Implementation protected MediaFormat getTrackFormat(int index){
            if(data==null)return MediaFormat.createVideoFormat("video/avc",320,240);
            MediaFormat format=MediaFormat.createAudioFormat("audio/raw",16000,1);
            format.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_FLOAT);
            format.setString(MediaFormat.KEY_LANGUAGE,"ja");
            return format;
        }
        @Implementation protected int getSampleFlags(){return 0;}
        @Implementation protected int getSampleTrackIndex(){return consumed?-1:0;}
        @Implementation protected void selectTrack(int n){}
        @Implementation protected long getSampleTime(){return 0;}
        @Implementation protected int readSampleData(ByteBuffer target,int offset){
            if(consumed)return -1;
            target.position(offset);target.put(data);return data.length;
        }
        @Implementation protected boolean advance(){consumed=true;return false;}
        @Implementation protected void release(){released=true;}
    }
    Job service;
    ServiceController<Job> ctrl;
    PowerManager.WakeLock lock;
    final Uri input=Uri.parse("content://test.hibiki/01");
    @Before public void create(){
        Extractor.prepare(null);
        Job.reset();Job.cancelled=false;Job.worker=null;
        ctrl=Robolectric.buildService(Job.class).create();service=ctrl.get();Draft.discard(service);
    }
    @After public void destroy() throws Exception{
        Extractor.gate.countDown();
        if(Job.worker!=null){Job.cancel();Job.worker.join(3000);shadowOf(Looper.getMainLooper()).idle();}
        ctrl.destroy();
        if(lock!=null)assertFalse("held after onDestroy",lock.isHeld());
    }
    void start()throws Exception{
        Job.state=Job.RUN;
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(new Intent().setData(input).putExtra("singleFolder",FlowTest.tree("primary:Movies")),0,1));
        assertEquals(Job.msg,Job.RUN,Job.state);
        assertTrue(Extractor.opened.await(15,TimeUnit.SECONDS));
        assertNotNull(Job.worker);
        assertNotNull(shadowOf(service).getLastForegroundNotification());
        assertFalse(shadowOf(service).isStoppedBySelf());
        if(Build.VERSION.SDK_INT>=35)assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,service.getForegroundServiceType());
        lock=ShadowPowerManager.getLatestWakeLock();assertNotNull(lock);assertTrue(lock.isHeld());
    }
    void finish(int state, String msg)throws Exception{
        Thread w=Job.worker;
        Extractor.gate.countDown();w.join(15000);
        assertFalse("worker did not finish",w.isAlive());
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(Job.worker);assertEquals(-1,Job.progress);
        assertTrue(Extractor.released);
        assertEquals(Job.msg,state,Job.state); assertTrue(Job.msg,Job.msg.contains(msg));
        ShadowService sh=shadowOf(service);
        assertTrue(sh.isStoppedBySelf()); assertTrue(sh.isForegroundStopped());
        assertNull(sh.getLastForegroundNotification());
        assertFalse(new File(service.getNoBackupFilesDir(),"pending.srt").exists());
    }
    @Test public void missingIntentStops(){
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(null,0,1));
        assertTrue(shadowOf(service).isStoppedBySelf());assertNull(Job.worker);
    }
    @Test public void foregroundPermissionDenied(){
        Job.state=Job.RUN;
        shadowOf(service).setThrowInStartForeground(new SecurityException("no foreground grant"));
        service.onStartCommand(new Intent().setData(input).putExtra("singleFolder",FlowTest.tree("primary:Movies")),0,1);
        assertTrue(shadowOf(service).isStoppedBySelf()); assertNull(Job.worker);
        assertEquals(Job.ERROR,Job.state); assertTrue(Job.msg.contains("无法启动后台处理"));
    }
    @Test public void videoWithoutAudio()throws Exception{
        start();finish(Job.ERROR,"未找到可读取的音轨");
    }
    @Test public void cannotReadMedia()throws Exception{
        Extractor.denied=true;start();finish(Job.ERROR,"无法读取视频");
    }
    @Test public void repeatStartThenCancel()throws Exception{
        start();Thread original=Job.worker;
        service.onStartCommand(new Intent().setData(Uri.parse("content://test.hibiki/02")),0,2);
        assertSame(original,Job.worker);assertEquals(input,Job.file);
        Job.cancel();finish(Job.IDLE,"已取消");assertNull(Job.file);assertEquals("",Job.body);
    }
    @Test @Config(sdk=35) public void systemTimeout()throws Exception{
        start();service.onTimeout(1,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
        finish(Job.ERROR,"系统已限制后台处理时间");
    }
}
