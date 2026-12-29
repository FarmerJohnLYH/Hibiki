package app.hibiki;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35},qualifiers="zh-rCN-w1100dp-h700dp-land-xhdpi")
public class PlaybackTest {
    @Test public void filenameOpensMxAndKeepsQueue()throws Exception{
        Job.reset();Job.subtitles=false;
        Context app=RuntimeEnvironment.getApplication();
        java.io.File fixture=java.io.File.createTempFile("clip",".mp4",app.getCacheDir());
        FlowTest.Provider provider=new FlowTest.Provider(){
            public android.os.ParcelFileDescriptor openFile(Uri uri,String mode)throws java.io.FileNotFoundException{
                return android.os.ParcelFileDescriptor.open(fixture,android.os.ParcelFileDescriptor.MODE_READ_ONLY);
            }
            public android.database.MatrixCursor query(Uri uri,String[] p,String s,String[] args,String order){
                android.database.MatrixCursor rows=new android.database.MatrixCursor(p);
                rows.addRow(new Object[]{"clip.mp4","primary:Movies/clip.mp4"});
                rows.addRow(new Object[]{"b.mkv","primary:Movies/b.mkv"});
                rows.addRow(new Object[]{"other.srt","primary:Movies/other.srt"});
                rows.addRow(new Object[]{"clip.srt","primary:Movies/clip.srt"});
                return rows;
            }
        };
        provider.attachInfo(app,null);ShadowContentResolver.registerProviderInternal(FlowTest.AUTH,provider);
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            Uri video=FlowTest.doc("primary:Movies/clip.mp4"),folder=FlowTest.tree("primary:Movies");
            Job.Item clip=new Job.Item(video,folder,"clip.mp4",false);
            Job.state=Job.RUN;
            LiveQueue<Job.Item> q=Job.queue=new LiveQueue<>(1);
            q.append(Arrays.asList(clip,new Job.Item(FlowTest.doc("primary:Movies/b.mkv"),folder,"b.mkv",false)));
            q.pause(0,true);a.refresh();
            QueuePanel panel=a.queuePanel;
            LinearLayout row=(LinearLayout)panel.adapter.getView(0,null,panel.list);
            TextView file=(TextView)((LinearLayout)((LinearLayout)row.getChildAt(0)).getChildAt(0)).getChildAt(1);
            assertTrue((file.getPaintFlags()&android.graphics.Paint.UNDERLINE_TEXT_FLAG)!=0);
            Intent expected=Playback.prepare(a,clip).setPackage(Playback.PRO);
            android.content.pm.ResolveInfo player=new android.content.pm.ResolveInfo();
            player.activityInfo=new android.content.pm.ActivityInfo();player.activityInfo.packageName=Playback.PRO;
            player.activityInfo.name="Player";player.activityInfo.exported=true;
            shadowOf(a.getPackageManager()).addResolveInfoForIntent(expected,player);
            assertTrue(file.isLongClickable());assertTrue(file.performClick());
            assertNull(shadowOf(a).getNextStartedActivity());
            org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(-3).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            Intent launch=null;
            for(int n=0;n<150&&launch==null;n++){
                Thread.sleep(10);shadowOf(Looper.getMainLooper()).idle();
                launch=shadowOf(a).getNextStartedActivity();
            }
            assertNotNull(ShadowToast.getTextOfLatestToast()+"",launch);assertEquals(Intent.ACTION_VIEW,launch.getAction());
            assertEquals("com.mxtech.videoplayer.pro",launch.getPackage());
            assertEquals("primary:Movies/clip.mp4",android.provider.DocumentsContract.getDocumentId(launch.getData()));assertEquals("video/mp4",launch.getType());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,launch.getFlags());
            Uri sub=launch.getClipData().getItemAt(0).getUri();
            assertEquals("primary:Movies/clip.srt",android.provider.DocumentsContract.getDocumentId(sub));
            assertEquals(sub,launch.getParcelableArrayExtra("subs.enable")[0]);
            assertEquals(sub,launch.getParcelableArrayExtra("subs")[0]);
            assertTrue(q.paused(0));assertEquals(2,q.size());
            assertNull(Playback.prepare(a,q.get(1)).getClipData());
            Job.subtitles=true;panel.adapter.getView(1,row,panel.list);
            assertFalse(file.isClickable());assertEquals(0,file.getPaintFlags()&android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        }finally{Job.reset();Job.subtitles=false;fixture.delete();}
    }
    @Test public void alwaysChooseWhenMxUnavailable(){
        List<Intent> calls=new ArrayList<>();
        Activity a=new Activity(){
            public void startActivity(Intent i){
                calls.add(i);
                if(i.getPackage()!=null)throw new ActivityNotFoundException();
            }
        };
        Uri video=Uri.parse("content://provider/movie"), sub=Uri.parse("content://provider/sub");
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(video,"video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);view.setClipData(ClipData.newRawUri("sub",sub));
        assertTrue(Playback.launch(a,view));
        assertEquals(3,calls.size());
        Intent chooser=calls.get(2);
        assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());
        Intent target=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertNull(target.getPackage());
        assertEquals(Intent.ACTION_VIEW,target.getAction());
        assertEquals(video,target.getData());
        assertEquals(sub,target.getClipData().getItemAt(0).getUri());
        assertEquals(video,chooser.getClipData().getItemAt(0).getUri());
        assertEquals(sub,chooser.getClipData().getItemAt(1).getUri());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,chooser.getFlags()&3);
    }
    @Test public void freeAndSystemFallback(){
        List<String> packages=new ArrayList<>();
        Activity fake=new Activity(){
            public void startActivity(Intent i){
                packages.add(i.getPackage());
                if(packages.size()==1)throw new ActivityNotFoundException();
            }
        };
        assertTrue(Playback.launch(fake,new Intent(Intent.ACTION_VIEW)));
        assertEquals(Arrays.asList("com.mxtech.videoplayer.pro","com.mxtech.videoplayer.ad"),packages);
        packages.clear();
        Activity none=new Activity(){
            public void startActivity(Intent i){packages.add(i.getPackage());throw new ActivityNotFoundException();}
        };
        assertFalse(Playback.launch(none,new Intent(Intent.ACTION_VIEW)));
        assertEquals(Arrays.asList(Playback.PRO,Playback.FREE,null),packages);
    }
}
