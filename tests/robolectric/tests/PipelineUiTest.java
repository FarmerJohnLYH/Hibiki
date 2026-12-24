package app.hibiki;

import android.app.Activity;
import android.content.*;
import android.media.AudioFormat;
import android.net.Uri;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Real Activity and inference, Linux host JNI. Replaces MediaCodec and the service dispatcher with PCM and this harness. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class PipelineUiTest {
    private static File asset(String name){return new File(System.getProperty("root"),"assets/"+name);}
    @Test public void inferenceToFile()throws Exception {
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            a.primary.performClick();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,shadowOf(a).getNextStartedActivity().getAction());
            Uri picked=FlowTest.doc("primary:Movies/日本語.wav");
            a.onActivityResult(MainActivity.OPEN,Activity.RESULT_OK,new Intent().setData(picked));
            assertEquals(Job.IDLE,Job.state);
            assertNull(shadowOf((android.app.Application)a.getApplication()).getNextStartedService());
            FlowTest.awaitFile(a);
            a.review.generate.performClick();
            assertEquals(Job.msg,Job.RUN,Job.state);
            Intent service=shadowOf((android.app.Application)a.getApplication()).getNextStartedService();
            assertEquals(picked,service.getData());
            assertEquals(Job.class.getName(),service.getComponent().getClassName());
            System.out.println("Activity -> foreground-service intent verified; passing PCM to Timeline");
            Path path=Paths.get(System.getenv("HIBIKI_PCM"));
            byte[] raw=Files.readAllBytes(path);
            FloatBuffer audio=FloatBuffer.allocate(raw.length/4+4096);
            AudioDecoder.Timeline timeline=new AudioDecoder.Timeline((x,n)->audio.put(x,0,n));
            timeline.configure(16000,1,AudioFormat.ENCODING_PCM_FLOAT,0);
            for(int i=0;i<raw.length;i+=4096)
                timeline.accept(ByteBuffer.wrap(raw,i,Math.min(4096,raw.length-i)),Math.round(i*1000000./64000));
            timeline.finish(); assertEquals(raw.length/4,audio.position());
            List<Cue> jp;
            try(Asr asr=new Asr(null,asset("asr").getAbsolutePath()+"/")){
                jp=Phrases.join(asr.recognize(Arrays.copyOf(audio.array(),audio.position()),0));
            }
            assertFalse(jp.isEmpty());
            System.out.println("ASR "+jp.size()+" segments. First: "+jp.get(0).text);
            List<Cue> zh=new ArrayList<>();
            try(NativeMt t=new NativeMt(asset("mt/ja-zh.gguf").getAbsolutePath(),0,2)){
                for(Cue c:jp){
                    String s=t.translate(Phrases.forTranslation(c.text));
                    assertFalse(s.isEmpty());
                    zh.add(new Cue(c.startMs,c.endMs,s));
                }
            }
            String generated=Subtitles.srt(zh);
            assertTrue(generated.contains(" --> "));
            Draft.keep(a,"日本語.srt",generated);
            Job.reset();
            ctrl.recreate();
            a=ctrl.get();
            assertEquals(Job.READY,Job.state);
            assertEquals(generated,Job.body);
            a.secondary.performClick();
            Intent save=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT,save.getAction());
            assertEquals("日本語.srt",save.getStringExtra(Intent.EXTRA_TITLE));
            Uri out=FlowTest.doc("primary:Movies/日本語.srt");
            File saved=new File("tmp/integration.srt");
            shadowOf(a.getContentResolver()).registerOutputStream(out,new FileOutputStream(saved));
            a.onActivityResult(MainActivity.SAVE,Activity.RESULT_OK,new Intent().setData(out));
            for(int k=0;k<400&&Job.state==Job.WRITING;k++)Thread.sleep(10);
            assertEquals(Job.msg,Job.SAVED,Job.state);
            assertArrayEquals(generated.getBytes(StandardCharsets.UTF_8),Files.readAllBytes(saved.toPath()));
            assertFalse(new File(a.getNoBackupFilesDir(),"pending.srt").exists());
            System.out.println("MT -> SRT -> restored Activity -> save stream verified, bytes "+saved.length());
        }
    }
}
