package app.hibiki;
import android.app.*;
import android.content.*;
import java.io.*;

final class Privacy {
    static final String VERSION="2026-12-29.3";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("privacy",0);}
    static boolean accepted(Context c){return VERSION.equals(prefs(c).getString("version",""));}
    static void playback(MainActivity a,Runnable open){
        if(!accepted(a))return;
        if(prefs(a).getBoolean("playback",false)){open.run();return;}
        new AlertDialog.Builder(a).setTitle("用外部播放器打开")
            .setMessage("将向 MX Player 或你选择的播放器提供文件名，以及视频和同名字幕的临时只读权限。播放器可读取这些内容。可在隐私与数据中恢复每次询问。")
            .setNegativeButton("取消",null)
            .setNeutralButton("仅本次",(d,w)->open.run())
            .setPositiveButton("今后允许",(d,w)->{
                if(!accepted(a))return;
                prefs(a).edit().putBoolean("playback",true).apply();
                open.run();
            }).show();
    }
    static void welcome(MainActivity a){
        AlertDialog d=new AlertDialog.Builder(a).setTitle("使用前请阅读隐私政策")
            .setMessage("识别和翻译都在本机完成。同意后，应用会恢复已有队列，读取你选择或分享的文件和授权目录，在本机保存文件名、字幕片段和进度。\n\n下载模型前会另行询问是否连接 GitHub，也可手动导入。允许外部播放后会向播放器提供视频和同名字幕。")
            .setNegativeButton("不同意并退出",(x,w)->a.finish())
            .setNeutralButton("隐私政策",null)
            .setPositiveButton("同意并继续",(x,w)->{
                prefs(a).edit().putString("version",VERSION).apply();
                a.initialize(null);
                if(a.started)a.activate();
            }).setCancelable(false).show();
        d.getButton(-3).setOnClickListener(v->read(a));
    }
    static void read(Activity a){
        StringBuilder b=new StringBuilder();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(a.getResources().openRawResource(R.raw.privacy),"UTF-8"))){
            String line;
            while((line=r.readLine())!=null)b.append(line).append('\n');
        }catch(IOException e){b.append("隐私政策读取失败，请重新安装");}
        new AlertDialog.Builder(a).setTitle("隐私政策").setMessage(b).setPositiveButton("返回",null).show();
    }
    static void controls(MainActivity a){
        new AlertDialog.Builder(a).setTitle("隐私与数据")
            .setItems(new String[]{"查看隐私政策","解除文件和目录授权","清除字幕来源记录","撤回同意并退出","系统应用信息与存储","外部播放恢复每次询问"},(d,i)->{
                if(i==0){read(a);return;}
                if(i==5){
                    prefs(a).edit().remove("playback").apply();
                    a.say("下次播放前会再次询问");return;
                }
                if(i==4){
                    try{a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+a.getPackageName())));}
                    catch(RuntimeException e){a.say("请在系统设置中打开应用信息");}
                    return;
                }
                String msg=i==1?"解除全部持久文件授权？已有任务可能需要重新选择文件，不会删除视频或字幕。":
                    i==2?"清除本机记录的字幕摘要和模型来源？已有字幕将无法再通过这些记录确认来源。":
                    "撤回后退出应用。下次启动将重新询问。已下载模型、授权和队列仍会保留。如需全部删除，请在系统应用信息中清除存储。";
                new AlertDialog.Builder(a).setMessage(msg).setNegativeButton("取消",null)
                    .setPositiveButton("确认",(x,w)->{
                        if(a.busy()||Job.state==Job.READY||Models.worker!=null||Job.worker!=null){
                            a.say("请先暂停任务并完成保存");return;
                        }
                        if(i==1){
                            ContentResolver cr=a.getContentResolver();
                            for(UriPermission p:cr.getPersistedUriPermissions()){
                                int flags=(p.isReadPermission()?1:0)|(p.isWritePermission()?2:0);
                                try{cr.releasePersistableUriPermission(p.getUri(),flags);}catch(SecurityException ignored){}
                            }
                            a.say(cr.getPersistedUriPermissions().isEmpty()?"已解除持久授权":"部分授权未解除，请检查系统设置");
                        }else if(i==2){
                            a.getSharedPreferences("subtitle_sources",0).edit().clear().apply();a.say("已清除来源记录");
                        }else{
                            prefs(a).edit().clear().apply();a.finishAffinity();
                        }
                    }).show();
            }).show();
    }
}
