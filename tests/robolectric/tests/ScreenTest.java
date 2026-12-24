package app.hibiki;
import android.graphics.*;
import android.view.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="zh-rCN-w393dp-h852dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
    @Test public void confirmation() throws Exception {
        Job.reset();Draft.discard(RuntimeEnvironment.getApplication());
        ConfirmationTest.register(RuntimeEnvironment.getApplication());
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();ConfirmationTest.choose(a,ConfirmationTest.video());
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            // Fixture duration for this screenshot. No video is distributed with the test.
            a.review.render("海边散步.mp4",1458000,false);
            View root=a.getWindow().getDecorView();
            int w=root.getWidth(),h=root.getHeight();
            root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            root.layout(0,0,w,h);
            assertTrue(a.review.getHeight()>0);
            Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bmp));
            try(OutputStream out=new FileOutputStream("tmp/Confirmation-api35.png")){
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,out));
            }
        }
    }
    @Test public void window() throws Exception {
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            View root=a.getWindow().getDecorView();
            int w=root.getWidth(),h=root.getHeight();
            assertTrue(w>0&&h>0);
            Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bmp));
            try (OutputStream out=new FileOutputStream("tmp/Hibiki-api35.png")){
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,out));
            }
            System.out.println("Screen dimensions "+w+" x "+h+", supports CJK "+a.title.getPaint().hasGlyph("离"));
        }
    }
}
