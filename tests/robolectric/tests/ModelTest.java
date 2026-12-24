package app.hibiki;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.View;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35})
public class ModelTest {
    Context context;
    File part,current;
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();
        Job.reset();Job.worker=null;Job.cancelled=false;Draft.discard(context);
        Models.reset(context);Models.clean(context);
        part=Models.staging(context);current=Models.current(context);
    }
    @After public void finish(){Models.clean(context);Models.reset(context);Job.reset();}
    private static void string(ByteBuffer b,String text){
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        b.putLong(data.length).put(data);
    }
    // Deliberately just a header. Native inference is exercised separately with actual GGUFs.
    private static byte[] sample(String arch,String... tokens){
        ByteBuffer b=ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46554747).putInt(3).putLong(1).putLong(2);
        string(b,"general.architecture");b.putInt(8);string(b,arch);
        string(b,"tokenizer.ggml.tokens");b.putInt(9).putInt(8).putLong(tokens.length);
        for(String s:tokens)string(b,s);
        string(b,"test");b.putInt(1).putLong(4).putInt(0).putLong(0);
        return b.array();
    }
    private static byte[] qwen(){return sample("qwen2",Gguf.Family.QWEN.tokens);}
    private void invalid(byte[] data)throws Exception{
        Files.write(part.toPath(),data);
        try{Gguf.inspect(part);fail("bad header accepted");}catch(IOException expected){}
    }
    @Test public void boundedHeaders()throws Exception{
        invalid(new byte[3]);invalid(new byte[4096]);
        invalid(sample("unknown",Gguf.Family.QWEN.tokens));invalid(sample("qwen2","<|im_end|>"));
        invalid(sample("llama",Gguf.Family.QWEN.tokens));
        for(int at:new int[]{8,16,24}){
            byte[] bad=qwen();
            ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).putLong(at,Long.MAX_VALUE);
            invalid(bad);
        }
    }
    @Test public void templates()throws Exception{
        String[] names={"hunyuan-dense","qwen2","qwen3","gemma2","llama"};
        int i=0;
        for(Gguf.Family f:Gguf.Family.values()){
            Files.write(part.toPath(),sample(names[i++],f.tokens));
            assertEquals(f,Gguf.inspect(part));
            String prompt=f.prompt("こんにちは");
            assertTrue(prompt.contains("こんにちは"));assertTrue(prompt.contains(f.tokens[0]));
        }
    }
    static Mt replying(String text){
        return new Mt(){
            public String translate(String s){return s.startsWith("明日")?"明天不会下雨。":text;}
            public void cancel(){}
            public void close(){}
        };
    }
    @Test public void atomicSwitch()throws Exception{
        assertFalse(Models.negation("明天会下雨。"));
        assertFalse(Models.negation("今天不会下雨。"));
        assertTrue(Models.negation("明天不会下雨。"));
        Files.write(current.toPath(),new byte[]{12});
        Models.copy(new ByteArrayInputStream(qwen()),part);
        for(String s:new String[]{"猫が好きです","我不喜欢猫。","[日] 猫","我喜欢狗。",""}){
            try{Models.verify(part,current,(file,type)->replying(s));fail();}catch(IOException expected){}
            assertArrayEquals(new byte[]{12},Files.readAllBytes(current.toPath()));
        }
        try{Models.verify(part,current,(file,type)->{throw new IOException();});fail();}catch(IOException expected){}
        assertArrayEquals(new byte[]{12},Files.readAllBytes(current.toPath()));
        assertEquals(Gguf.Family.QWEN,Models.verify(part,current,(file,type)->replying("我喜欢猫。")));
        assertFalse(part.exists());assertArrayEquals(qwen(),Files.readAllBytes(current.toPath()));
        assertTrue(Models.active(context));assertTrue(Models.reset(context));assertFalse(Models.active(context));
    }
    @Test public void cancelledCopy()throws Exception{
        Files.write(current.toPath(),new byte[]{6});
        try{Models.copy(new ByteArrayInputStream(new byte[16]),part);fail();}catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{Models.copy(new ByteArrayInputStream(qwen()),part);fail();}
        catch(InterruptedException expected){}finally{Thread.interrupted();}
        Models.clean(context);assertFalse(part.exists());assertEquals(1,current.length());
    }
    @Test public void manualPickerAndBusyState(){
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();a.model.performClick();
            AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            Intent pick=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,pick.getAction());
            assertTrue(pick.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false));
            assertTrue(pick.hasCategory(Intent.CATEGORY_OPENABLE));
            a.onActivityResult(MainActivity.MODEL,Activity.RESULT_CANCELED,null);
            assertFalse(Models.active(a));
            Job.state=Job.RUN;a.refresh();assertEquals(View.GONE,a.model.getVisibility());
            Job.state=Job.IDLE;a.refresh();assertEquals(View.VISIBLE,a.model.getVisibility());
        }
    }
    @Test public void refusedBindingReleasesConnection()throws Exception{
        boolean[] unbound={false};
        Context app=new ContextWrapper(context){
            @Override public Context getApplicationContext(){return this;}
            @Override public boolean bindService(Intent i,ServiceConnection s,int flags){return false;}
            @Override public void unbindService(ServiceConnection s){unbound[0]=true;}
        };
        try{RemoteMt.load(app,part,Gguf.Family.HY);fail();}catch(IOException expected){}
        assertTrue(unbound[0]);
    }
    @Test public void binderDeathDiscardsSession()throws Exception{
        Files.write(part.toPath(),qwen());
        ServiceConnection[] conn={null};
        Binder stub=new Binder(){
            @Override protected boolean onTransact(int code,Parcel input,Parcel output,int flags){
                input.enforceInterface(ModelService.API);
                if(code==ModelService.CANCEL)return true;
                String s=input.readString();
                if(code==ModelService.LOAD)assertEquals("QWEN",s);
                output.writeInt(1);output.writeString(code==ModelService.RUN?"译文":code==ModelService.RUN_EN?"英语译文":"");
                return true;
            }
        };
        Context app=new ContextWrapper(context){
            @Override public Context getApplicationContext(){return this;}
            @Override public boolean bindService(Intent i,ServiceConnection s,int flags){
                conn[0]=s;s.onServiceConnected(i.getComponent(),stub);return true;
            }
            @Override public void unbindService(ServiceConnection s){conn[0]=null;}
        };
        try(Mt t=RemoteMt.load(app,part,Gguf.Family.QWEN)){
            assertEquals("译文",t.translate("日本語"));
            assertEquals("英语译文",t.translateEnglish("English"));
            conn[0].onServiceDisconnected(null);
            try{t.translate("日本語");fail();}catch(Exception expected){}
        }
        assertNull(conn[0]);
    }
}
