package app.hibiki;

import android.app.*;
import android.content.Intent;
import android.os.*;

public final class DownloadService extends Service {
    private static final String CHANNEL="downloads";
    private final Handler main=new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock lock;
    private Thread task;
    private int startId;

    @Override public IBinder onBind(Intent intent){return null;}
    private Notification notification(){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notify)
            .setVisibility(Notification.VISIBILITY_SECRET).setContentTitle("下载离线模型").setContentText(Models.status)
            .setContentIntent(PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_IMMUTABLE))
            .setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100,ModelDownload.progress,ModelDownload.progress==0).build();
    }
    private void tick(){
        if(task!=Models.worker){stopSelf(startId);return;}
        try{getSystemService(NotificationManager.class).notify(102,notification());}
        catch(RuntimeException ignored){}
        main.postDelayed(this::tick,1000);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(!Privacy.accepted(this)){stopSelf(id);return START_NOT_STICKY;}
        startId=id;
        Thread next=Models.worker;
        if(next==null||!"model-download".equals(next.getName())){stopSelf(id);return START_NOT_STICKY;}
        if(next==task)return START_NOT_STICKY;
        task=next;
        main.removeCallbacksAndMessages(null);
        try{
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"模型下载",NotificationManager.IMPORTANCE_LOW));
            startForeground(102,notification());
            if(lock==null)lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Hibiki:Download");
            lock.setReferenceCounted(false);
            lock.acquire(6*3600000L);
            task.start();
            tick();
        }catch(RuntimeException error){
            Models.notice="后台下载启动失败，请返回应用重试";
            Models.signal=null;Models.worker=null;stopSelf(id);
        }
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int id,int type){
        if(task==Models.worker)Models.cancel();
        stopSelf();
    }
    @Override public void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
}
