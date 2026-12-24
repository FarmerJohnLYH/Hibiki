package app.hibiki;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.*;
import android.content.res.AssetFileDescriptor;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class FilesIO {
    static NativeMt translator(Context context)throws IOException{
        try(AssetFileDescriptor fd=context.getAssets().openFd("mt/ja-zh.gguf")){
            if(fd.getLength()!=1348432160L || fd.getStartOffset()%32!=0)
                throw new IOException("翻译模型不完整，请重新安装应用。");
            int threads=Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()));
            return new NativeMt("/proc/self/fd/"+fd.getParcelFileDescriptor().getFd(),
                    fd.getStartOffset(),threads);
        }
    }
    static long duration(Context c,Uri u){
        android.media.MediaMetadataRetriever r=null;
        try{
            r=new android.media.MediaMetadataRetriever();
            r.setDataSource(c,u);
            long ms=Long.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
            return ms>0?ms:-1;
        }catch(Exception ignored){return -1;}
        finally{if(r!=null)try{r.release();}catch(Exception ignored){}}
    }
    static String name(Context c,Uri u){return subtitleName(displayName(c,u));}
    static String displayName(Context c,Uri u){
        String s=null;
        try(Cursor cur=c.getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cur!=null&&cur.moveToFirst())s=cur.getString(cur.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
        }catch(Exception ignored){}
        if(s==null||s.length()>4096||s.trim().isEmpty())return "";
        return s.replaceAll("[/\\\\\\p{Cntrl}\\p{Cf}&&[^\\u200d]]","_").trim();
    }
    static String subtitleName(String s){
        int n=s.lastIndexOf('.');
        if(n>0)s=s.substring(0,n);
        s=s.trim();
        return (s.length()==0?"字幕":s)+".srt";
    }
    static String parent(Uri u){
        try{
            String id=DocumentsContract.getDocumentId(u);
            int n=id.lastIndexOf('/');
            return n>0?id.substring(0,n):null;
        }catch(Exception e){return null;}
    }
    static Uri suggested(Uri u){
        String p=parent(u);
        return p==null?null:DocumentsContract.buildDocumentUri(u.getAuthority(),p);
    }
    static boolean sameParent(Uri file,Uri folder){
        if(file==null||folder==null)return false;
        try{
            String parent=parent(file);
            return parent!=null&&Objects.equals(file.getAuthority(),folder.getAuthority())&&
                "com.android.externalstorage.documents".equals(file.getAuthority())&&parent.equals(DocumentsContract.getTreeDocumentId(folder));
        }catch(Exception ignored){return false;}
    }
    static Uri authorized(Context c,Uri file){
        for(UriPermission p:c.getContentResolver().getPersistedUriPermissions()){
            if(p.isWritePermission()&&p.isReadPermission()&&sameParent(file,p.getUri()))return p.getUri();
        }
        return null;
    }
    static void remember(Context c,Uri tree){
        try{
            ContentResolver cr=c.getContentResolver();
            int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            cr.takePersistableUriPermission(tree,flags);
            for(UriPermission p:cr.getPersistedUriPermissions()){
                if(!tree.equals(p.getUri())&&DocumentsContract.isTreeUri(p.getUri()))cr.releasePersistableUriPermission(p.getUri(),flags);
            }
        }catch(Exception ignored){}
    }
    static void write(Context c,Uri target,String body)throws IOException{
        try(OutputStream out=c.getContentResolver().openOutputStream(target,"w")){
            if(out==null)throw new IOException("无法打开保存位置");
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }
    static final class Exists extends IOException {}
    static void saveIn(Context c, Uri tree,String name,String content)throws Exception{
        ContentResolver cr=c.getContentResolver();
        String id=DocumentsContract.getTreeDocumentId(tree);
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,id);
        Uri kids=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        try(Cursor cur=cr.query(kids,new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(cur==null)throw new IOException("无法查看该文件夹");
            while(cur.moveToNext())if(name.equalsIgnoreCase(cur.getString(0)))throw new Exists();
        }
        Uri dest=DocumentsContract.createDocument(cr,parent,"application/x-subrip",name);
        if(dest==null)throw new IOException("无法新建字幕文件");
        try{write(c,dest,content);}
        catch(Exception e){
            try{DocumentsContract.deleteDocument(cr,dest);}catch(Exception ignored){}
            throw e;
        }
    }
}
