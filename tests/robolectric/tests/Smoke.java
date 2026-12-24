package app.hibiki;
import android.app.*;
import android.os.*;
import android.view.*;
import android.content.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35}, qualifiers="zh-rCN-w360dp-h800dp-port-xhdpi")
public class Smoke {
 @Test public void launch() {
    try (ActivityController<MainActivity> ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a=ctrl.get();
      assertEquals("离线视频字幕",a.title.getText().toString());
      assertEquals("选择视频",a.primary.getText().toString());
      assertEquals(View.GONE,a.bar.getVisibility());
      assertEquals(Job.IDLE,Job.state);
      assertNull(Job.worker);
      assertTrue(a.primary.isEnabled());
      System.out.println("SDK " + Build.VERSION.SDK_INT+" launch passed");
    }
 }
}
