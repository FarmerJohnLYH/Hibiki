package app.hibiki;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;

final class Downloads {
    static final String DIR="Download/Hibiki/";
    static Uri find(Context c,String name)throws IOException{
        Uri root=MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        try(Cursor cur=c.getContentResolver().query(root,new String[]{"_id"},
                "relative_path=? AND _display_name=?",new String[]{DIR,name},null)){
            if(cur==null)throw new IOException("无法检查下载目录");
            return cur.moveToFirst()?ContentUris.withAppendedId(root,cur.getLong(0)):null;
        }
    }
    static void save(Context c,String name,String text)throws Exception{
        if(find(c,name)!=null)throw new FilesIO.Exists();
        ContentResolver cr=c.getContentResolver();
        ContentValues row=new ContentValues();
        row.put("_display_name",name);
        row.put("mime_type","application/x-subrip");
        row.put("relative_path",DIR);
        row.put("is_pending",1);
        Uri dest=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,row);
        if(dest==null)throw new IOException("下载目录不可写");
        try{
            FilesIO.write(c,dest,text);
            row.clear();row.put("is_pending",0);
            if(cr.update(dest,row,null,null)!=1)throw new IOException("未保存字幕");
        }catch(Exception e){
            try{cr.delete(dest,null,null);}catch(Exception ignored){}
            throw e;
        }
    }
}
