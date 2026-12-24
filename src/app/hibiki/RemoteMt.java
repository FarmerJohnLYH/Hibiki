package app.hibiki;

import android.content.*;
import android.os.*;
import java.io.*;
import java.util.concurrent.*;

/** Invoke from a worker. Timeout or binder death invalidates the whole translation session. */
final class RemoteMt implements Mt,ServiceConnection {
    private final Context context;
    private final CountDownLatch ready=new CountDownLatch(1);
    private final ExecutorService rpc=Executors.newSingleThreadExecutor();
    private volatile IBinder remote;
    private volatile boolean failed;
    private boolean bound;
    private RemoteMt(Context c){context=c.getApplicationContext();}
    static RemoteMt load(Context c,File file,Gguf.Family family)throws Exception{
        RemoteMt t=new RemoteMt(c);
        boolean ok=false;
        try{
            t.bound=true;
            boolean connected=t.context.bindService(new Intent(t.context,ModelService.class),t,Context.BIND_AUTO_CREATE);
            if(!connected||!t.ready.await(20,TimeUnit.SECONDS)||t.remote==null)throw new IOException();
            t.call(ModelService.LOAD,family.name(),file,180);
            ok=true;
            return t;
        }finally{if(!ok)t.close();}
    }
    @Override public void onServiceConnected(ComponentName n,IBinder b){
        if(!failed)remote=b;
        ready.countDown();
    }
    @Override public void onNullBinding(ComponentName n){onServiceDisconnected(n);}
    @Override public void onBindingDied(ComponentName n){onServiceDisconnected(n);}
    @Override public void onServiceDisconnected(ComponentName n){failed=true;remote=null;ready.countDown();}
    private String invoke(int code,String value,File weights)throws IOException,RemoteException{
        IBinder b=remote;
        if(b==null||failed)throw new IOException();
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try{
            in.writeInterfaceToken(ModelService.API);
            in.writeString(value);
            if(weights!=null){
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(weights,ParcelFileDescriptor.MODE_READ_ONLY)){
                    // Hand the parcel its own descriptor, releasing our copy before inference starts.
                    fd.writeToParcel(in,Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
                }
            }
            if(!b.transact(code,in,out,0)||out.dataSize()>65536||out.readInt()!=1)throw new IOException();
            String reply=out.readString();
            if(reply==null)throw new IOException();
            return reply;
        }finally{in.recycle();out.recycle();}
    }
    private String call(int code,String value,File weights,int seconds)throws Exception{
        Future<String> f=rpc.submit(()->invoke(code,value,weights));
        try{return f.get(seconds,TimeUnit.SECONDS);}
        catch(Exception e){failed=true;cancel();f.cancel(true);throw e;}
    }
    @Override public String translate(String text)throws Exception{
        return request(ModelService.RUN,text);
    }
    @Override public String translateEnglish(String text)throws Exception{
        return request(ModelService.RUN_EN,text);
    }
    private String request(int method,String text)throws Exception{
        String result=call(method,text,null,120);
        if(result.isEmpty()||result.contains("[日]")||result.contains("[英]")||result.contains("-->")||result.contains("\n")||
           result.contains("\r")||result.length()>3*text.length()+24)throw new IOException();
        return result;
    }
    @Override public void cancel(){
        IBinder b=remote;
        if(b==null)return;
        Parcel p=Parcel.obtain();
        try{p.writeInterfaceToken(ModelService.API);b.transact(ModelService.CANCEL,p,null,IBinder.FLAG_ONEWAY);}
        catch(Exception ignored){}finally{p.recycle();}
    }
    @Override public void close(){
        if(!failed&&remote!=null){
            try{call(ModelService.CLOSE,"",null,3);}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(Exception ignored){}
        }
        failed=true;remote=null;
        if(bound){bound=false;try{context.unbindService(this);}catch(Exception ignored){}}
        rpc.shutdownNow();
    }
}
