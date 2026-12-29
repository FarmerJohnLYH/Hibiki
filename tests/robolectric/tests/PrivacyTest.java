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
