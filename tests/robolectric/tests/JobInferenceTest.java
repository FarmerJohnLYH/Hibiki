package app.hibiki;
import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import java.nio.file.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercise APK asset extraction, host ORT inference and local subtitle generation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, shadows=JobServiceTest.Extractor.class)
public class JobInferenceTest {
    @Test public void complete()throws Exception{
        byte[] pcm=Files.readAllBytes(Paths.get(System.getenv("HIBIKI_PCM")));
        assertTrue("Please use up to 16 s PCM",pcm.length>0&&pcm.length<=1048576);
        JobServiceTest.Extractor.prepare(pcm);
        JobServiceTest.Extractor.gate.countDown();
        Job.reset();Job.state=Job.RUN;Job.cancelled=false;
        ServiceController<Job> ctrl=Robolectric.buildService(Job.class).create();
        Job j=ctrl.get();
        try{
            Draft.discard(j);
            Models.reset(j);
            boolean corrupt=android.os.Build.VERSION.SDK_INT==26;
            if(corrupt)Files.write(Models.current(j).toPath(),new byte[]{1,2,3});
            try(android.content.res.AssetFileDescriptor fd=j.getAssets().openFd("mt/ja-zh.gguf")){
                assertEquals(1348432160L,fd.getLength());
                assertEquals(0,fd.getStartOffset()%32);
                System.out.println("GGUF offset "+fd.getStartOffset());
            }
            boolean english="en".equals(System.getenv("HIBIKI_LANGUAGE"));
            int status=j.onStartCommand(new Intent().putExtra(Job.ENGLISH,english).setData(Uri.parse("content://test.hibiki/ja")),0,1);
            assertEquals(Service.START_NOT_STICKY,status);
            Thread run=Job.worker;
            assertNotNull(Job.msg,run);
            String before="";
            for(int k=0;k<1350&&run.isAlive();k++){
                if(!Job.msg.equals(before))System.out.println("Progress "+(before=Job.msg));
                run.join(200);
            }
            assertFalse(run.isAlive());
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(Job.worker);assertEquals(Job.msg,Job.READY,Job.state);
            assertTrue(JobServiceTest.Extractor.released);
            assertTrue(shadowOf(j).isStoppedBySelf());
            assertTrue(shadowOf(j).isForegroundStopped());
            assertTrue(Job.body.contains(" --> "));
            assertFalse(Job.body.contains("[英]")||Job.body.contains("[日]"));
            if(english){
                assertTrue(new File(j.getNoBackupFilesDir(),"zipformer-en-20230626/tokens.txt").isFile());
                assertFalse(new File(j.getNoBackupFilesDir(),"haas-ja-v15-int8").exists());
                assertTrue(Job.body,Job.body.contains("家具")||Job.body.contains("灰尘"));
            }
            assertEquals(Job.msg,corrupt,Job.msg.contains("改用内置模型"));
            assertTrue(new File(j.getNoBackupFilesDir(),"pending.srt").exists());
            String body=Job.body;
            Job.reset();Draft.restore(j);assertEquals(body,Job.body);
            Files.write(Paths.get("tmp/service.srt"),body.getBytes(StandardCharsets.UTF_8));
            System.out.println("Saved draft: "+body.replace("\r\n"," "));
        }finally{
            if(Job.worker!=null)Job.cancel();
            Models.reset(j);
            ctrl.destroy();
        }
    }
}
