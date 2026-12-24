package app.hibiki;
import android.content.*;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import org.robolectric.shadows.ShadowContentResolver;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Host-side binder test using the real endpoint and JNI, no device process isolation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class ExternalSessionTest {
    @Test public void descriptorAndTranslation()throws Exception{
        File file=new File(System.getenv("HIBIKI_EXTERNAL"));
        assertTrue(file.isFile());
        Gguf.Family family=Gguf.inspect(file);
        ServiceController<ModelService> ctl=Robolectric.buildService(ModelService.class).create();
        IBinder b=ctl.get().onBind(new Intent());
        Context app=new ContextWrapper(RuntimeEnvironment.getApplication()){
            @Override public Context getApplicationContext(){return this;}
            @Override public boolean bindService(Intent i,ServiceConnection s,int flags){
                s.onServiceConnected(i.getComponent(),b);return true;
            }
            @Override public void unbindService(ServiceConnection s){}
        };
        FlowTest.Provider provider=new FlowTest.Provider(){
            @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
                if(!"r".equals(mode))throw new FileNotFoundException();
                return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            }
        };
        android.content.pm.ProviderInfo info=new android.content.pm.ProviderInfo();
        info.authority="test.external";info.exported=true;info.applicationInfo=app.getApplicationInfo();
        provider.attachInfo(app,info);
        ShadowContentResolver.registerProviderInternal("test.external",provider);
        try{
            Models.reset(app);
            Models.start(app,Uri.parse("content://test.external/import.gguf"),true);
            Thread t=Models.worker;
            if(t!=null)t.join(180000);
            assertNull(Models.worker);
            System.out.println("Trial: "+Models.notice);
            assertTrue(Models.notice,Models.active(app));
            assertEquals(file.length(),Models.current(app).length());
            assertFalse(Models.staging(app).exists());
            try(Mt mt=RemoteMt.load(app,Models.current(app),family)){
            String x=mt.translate("猫が好きです。");
            String y=mt.translate("明日は雨が降りません。");
            System.out.println(family+" "+x+" "+y);
            assertTrue(Models.passes(x));assertTrue(Models.negation(y));
            assertTrue(Models.negation(mt.translateEnglish("It will not rain tomorrow.")));
            }
        }finally{Models.reset(app);ctl.destroy();}
    }
}
