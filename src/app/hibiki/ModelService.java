package app.hibiki;

import android.app.Service;
import android.content.Intent;
import android.os.*;

/** Only this isolated, non-exported process opens user weights with native code.
 * A client passes a read-only descriptor and one cue per request, never a URI. */
public final class ModelService extends Service {
    static final String API="app.hibiki.IMt";
    static final int LOAD=IBinder.FIRST_CALL_TRANSACTION, RUN=LOAD+1, CANCEL=LOAD+2, CLOSE=LOAD+3, RUN_EN=LOAD+4;
    private volatile NativeMt current;
    private final Object work=new Object();
    private volatile boolean stopped,aborted;
    private void closeModel(){
        synchronized(work){
            NativeMt m=current;current=null;
            if(m!=null)m.close();
        }
    }
    private final Binder endpoint=new Binder(){
        @Override protected boolean onTransact(int code,Parcel in,Parcel out,int flags)throws RemoteException{
            if(code<LOAD||code>RUN_EN)return super.onTransact(code,in,out,flags);
            in.enforceInterface(API);
            if(code==CANCEL){
                aborted=true;
                NativeMt m=current;
                if(m!=null)m.cancel();
                return true;
            }
            if(out==null)return false;
            synchronized(work){
                try{
                    if(stopped)throw new IllegalStateException();
                    String value="";
                    if(code==LOAD){
                        aborted=false;
                        closeModel();
                        Gguf.Family type=Gguf.Family.valueOf(in.readString());
                        try(ParcelFileDescriptor fd=ParcelFileDescriptor.CREATOR.createFromParcel(in)){
                            int threads=Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()));
                            current=new NativeMt("/proc/self/fd/"+fd.getFd(),type,threads);
                            if(stopped||aborted){closeModel();throw new IllegalStateException();}
                        }
                    }else if(code==RUN||code==RUN_EN){
                        String input=in.readString();
                        if(input==null||input.length()>4096||current==null)throw new IllegalStateException();
                        value=code==RUN_EN?current.translateEnglish(input):current.translate(input);
                    }else closeModel();
                    out.writeInt(1);out.writeString(value);
                }catch(Throwable error){out.writeInt(0);}
                return true;
            }
        }
    };
    @Override public IBinder onBind(Intent intent){return endpoint;}
    @Override public void onDestroy(){
        stopped=true;
        NativeMt m=current;
        if(m!=null)m.cancel();
        new Thread(this::closeModel,"external-close").start();
        super.onDestroy();
    }
}
