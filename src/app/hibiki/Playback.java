package app.hibiki;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.webkit.MimeTypeMap;
import java.io.IOException;
import java.util.Locale;

final class Playback {
    static final String PRO="com.mxtech.videoplayer.pro", FREE="com.mxtech.videoplayer.ad";

    static Intent prepare(Context context,Job.Item item)throws IOException{
        Uri video=Job.readable(context,item);
        if(!"content".equals(video.getScheme()))throw new IOException();
        String type=null;
        try{type=context.getContentResolver().getType(video);}catch(RuntimeException ignored){}
        if(!media(type)){
            String ext=item.title.substring(item.title.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            type=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        }
        Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(video,media(type)?type:"video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra("title",item.title).putExtra("filename",item.title);
        if(!item.saving){
            try{
                Uri sub=subtitle(context,item);
                if(sub!=null){
                    // ClipData grants access to this document only. Extras alone don't grant access.
                    intent.setClipData(ClipData.newRawUri("subtitle",sub));
                    intent.putExtra("subs",new Uri[]{sub}).putExtra("subs.enable",new Uri[]{sub})
                        .putExtra("subs.filename",new String[]{item.output});
                }
            }catch(RuntimeException ignored){} // A missing sidecar must not block playback.
        }
        return intent;
    }
    private static boolean media(String type){
        return type!=null&&(type.startsWith("video/")||type.startsWith("audio/"));
    }
    static Uri subtitle(Context context,Job.Item item){
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(item.folder,FilesIO.directoryId(item.folder));
        try(Cursor rows=context.getContentResolver().query(children,new String[]{"_display_name","document_id"},null,null,null)){
            while(rows!=null&&rows.moveToNext())if(item.output.equalsIgnoreCase(rows.getString(0)))
                return DocumentsContract.buildDocumentUriUsingTree(item.folder,rows.getString(1));
        }
        return null;
    }
    private static void open(Activity activity,Intent view){
        if(view.getPackage()!=null){activity.startActivity(view);return;}
        Intent chooser=Intent.createChooser(view,"选择播放器");
        if(view.getData()!=null){
            ClipData grants=ClipData.newRawUri("video",view.getData());
            if(view.getClipData()!=null)grants.addItem(view.getClipData().getItemAt(0));
            chooser.setClipData(grants);
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        activity.startActivity(chooser);
    }
    static boolean launch(Activity activity,Intent request){
        for(String pkg:new String[]{PRO,FREE,null}){
            Intent view=new Intent(request).setPackage(pkg);
            try{
                open(activity,view);
                return true;
            }catch(SecurityException denied){
                if(view.getClipData()!=null)try{
                    open(activity,new Intent(Intent.ACTION_VIEW).setPackage(pkg)
                        .setDataAndType(view.getData(),view.getType()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    return true;
                }catch(RuntimeException ignored){}
            }catch(RuntimeException unavailable){}
        }
        return false;
    }
}
