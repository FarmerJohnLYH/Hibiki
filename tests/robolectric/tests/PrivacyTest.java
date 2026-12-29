package app.hibiki;
import android.app.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},application=Application.class)
public class PrivacyTest {
    @Before public void firstInstall(){Privacy.prefs(RuntimeEnvironment.getApplication()).edit().clear().commit();}
    AlertDialog dialog(){return ShadowAlertDialog.getLatestAlertDialog();}
    @Test public void playbackIsOptional(){
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            int[] count={0};
            Runnable open=()->count[0]++;
            Privacy.playback(a,open);assertEquals(0,count[0]);
            tap(-1);
            Privacy.playback(a,open);tap(-2);assertEquals(0,count[0]);
            Privacy.playback(a,open);tap(-3);assertEquals(1,count[0]);
            Privacy.playback(a,open);assertEquals(1,count[0]);tap(-1);
            Privacy.playback(a,open);assertEquals(3,count[0]);
            Privacy.controls(a);dialog().getListView().performItemClick(null,5,5);
            Privacy.playback(a,open);assertEquals(3,count[0]);
        }
    }
    void tap(int id){
        dialog().getButton(id).performClick();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
    @Test public void shareAndServicesBeforeConsent(){
        android.content.Intent share=new android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("video/mp4").putExtra(android.content.Intent.EXTRA_STREAM,android.net.Uri.parse("content://fixture/sample.mp4"));
        try(var c=Robolectric.buildActivity(MainActivity.class,share).setup()){
            MainActivity a=c.get();
            a.onNewIntent(share);
            a.receive(share);a.pick(MainActivity.OPEN);a.download(0);a.notifications();
            assertNull(a.selected);assertNull(a.primary);assertNull(Models.worker);
            assertNull(Shadows.shadowOf(a).getNextStartedActivity());
            assertNull(Shadows.shadowOf(a).getLastRequestedPermission());
            var j=Robolectric.buildService(Job.class).create();
                var m=Robolectric.buildService(DownloadService.class).create();try{
                j.get().onStartCommand(new android.content.Intent().putExtra("restore",true),0,1);
                m.get().onStartCommand(new android.content.Intent(),0,1);
                assertNull(Job.worker);assertNull(Models.worker);
                assertTrue(Shadows.shadowOf(j.get()).isStoppedBySelf());
                assertTrue(Shadows.shadowOf(m.get()).isStoppedBySelf());
            }finally{m.destroy();j.destroy();}
        }
    }
    @Test public void reject(){
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            assertNull(a.primary);assertFalse(Privacy.accepted(a));
            dialog().getButton(-2).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(a.isFinishing());assertFalse(Privacy.accepted(a));
        }
    }
    @Test public void localPolicyAndCancelDownload(){
        try(var c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();
            AlertDialog gate=dialog();
            gate.getButton(-3).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(org.robolectric.Shadows.shadowOf(dialog()).getMessage().toString().contains("GitHub"));
            assertNull(a.primary);dialog().dismiss();
            gate.getButton(-1).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(Privacy.accepted(a));assertNotNull(a.primary);
            a.download(0);dialog().getButton(-2).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertNull(Models.worker);
            Privacy.controls(a);dialog().getListView().performItemClick(null,3,3);
            dialog().getButton(-1).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertFalse(Privacy.accepted(a));
        }
    }
}
