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
        return translator(context,1);
    }
    static NativeMt translator(Context context,int lanes)throws IOException{
        return new NativeMt(HaasFiles.translation(context).getAbsolutePath(),0,
            Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()/lanes)));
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
    static String directoryId(Uri tree){
        try{return DocumentsContract.getDocumentId(tree);}
        catch(IllegalArgumentException e){return DocumentsContract.getTreeDocumentId(tree);}
    }
    static final String STORAGE="com.android.externalstorage.documents";
    static String location(Context c,Uri u){
        if(STORAGE.equals(u.getAuthority()))return parent(u);
        if(android.os.Build.VERSION.SDK_INT<29)return null;
        String authority=u.getAuthority();
        if("com.android.providers.media.documents".equals(authority)||"com.android.providers.downloads.documents".equals(authority)){
            try{
                Uri media=MediaStore.getMediaUri(c,u);
                if(media!=null&&"media".equals(media.getAuthority())){
                    String dir=location(c,media);
                    if(dir!=null)return dir;
                }
            }catch(Exception ignored){}
        }
        if(!"media".equals(authority)&&!"com.android.providers.media.documents".equals(authority)
                &&!"com.android.providers.downloads.documents".equals(authority))return null;
        try(Cursor cur=c.getContentResolver().query(u,new String[]{"relative_path","volume_name"},null,null,null)){
            if(cur==null||!cur.moveToFirst())return null;
            String path=cur.getString(0),volume=cur.getString(1);
            if(path==null||volume==null||path.contains("..")||path.startsWith("/")||path.contains(":"))return null;
            if(volume.equals("external_primary"))volume="primary";
            else if(volume.matches("(?i)[0-9a-f]{4}-[0-9a-f]{4}"))volume=volume.toUpperCase(Locale.ROOT);
            else return null;
            return volume+":"+path.replaceFirst("/+$","");
        }catch(Exception e){return null;}
    }
    static Uri under(Uri grant,String id){
        if(id==null||!STORAGE.equals(grant.getAuthority()))return null;
        String root=DocumentsContract.getTreeDocumentId(grant);
        if(!id.equals(root)&&!id.startsWith(root.endsWith(":")?root:root+"/"))return null;
        for(String part:id.split("/"))if(part.equals("..")||part.equals("."))return null;
        return DocumentsContract.buildDocumentUriUsingTree(grant,id);
    }
    static String sourceDirectory(Context c,Uri file){
        String id=location(c,file);
        if(id==null){
            // Resolve the descriptor already granted by the picker, never open a raw path.
            try(android.os.ParcelFileDescriptor fd=c.getContentResolver().openFileDescriptor(file,"r")){
                String path=android.system.Os.readlink("/proc/self/fd/"+fd.getFd());
                String root=android.os.Environment.getExternalStorageDirectory().getAbsolutePath()+"/";
                int end=path.lastIndexOf('/');
                if(path.startsWith(root)&&end>root.length())id="primary:"+path.substring(root.length(),end);
                else if(path.matches("/storage/[0-9a-fA-F]{4}-[0-9a-fA-F]{4}/.+/.+"))
                    id=path.substring(9,18).toUpperCase(Locale.ROOT)+":"+path.substring(19,end);
            }catch(Exception ignored){}
        }
        return id;
    }
    static Uri authorized(Context c,Uri file){
        return authorized(c,file,sourceDirectory(c,file));
    }
    static Uri authorized(Context c,Uri file,String id){
        for(UriPermission p:c.getContentResolver().getPersistedUriPermissions()){
            if(p.isWritePermission()&&p.isReadPermission()&&DocumentsContract.isTreeUri(p.getUri())){
                Uri match=id==null?verifiedParent(c,p.getUri(),file):under(p.getUri(),id);
                if(match!=null)return match;
            }
        }
        return null;
    }
    // An opaque provider URI may point to a different file with the same display name.
    private static Uri verifiedParent(Context c,Uri tree,Uri source){
        ContentResolver cr=c.getContentResolver();
        String name=displayName(c,source);
        if(name.isEmpty())return null;
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,directoryId(tree));
        try(Cursor rows=cr.query(children,new String[]{Document.COLUMN_DISPLAY_NAME,Document.COLUMN_DOCUMENT_ID},null,null,null)){
            while(rows!=null&&rows.moveToNext()){
                if(!name.equals(rows.getString(0)))continue;
                Uri candidate=DocumentsContract.buildDocumentUriUsingTree(tree,rows.getString(1));
                if(DocumentsContract.isDocumentUri(c,source)&&source.getAuthority().equals(tree.getAuthority())
                        &&DocumentsContract.getDocumentId(source).equals(rows.getString(1)))return tree;
                try(android.os.ParcelFileDescriptor a=cr.openFileDescriptor(source,"r");
                    android.os.ParcelFileDescriptor b=cr.openFileDescriptor(candidate,"r")){
                    android.system.StructStat x=android.system.Os.fstat(a.getFileDescriptor());
                    android.system.StructStat y=android.system.Os.fstat(b.getFileDescriptor());
                    if(android.system.OsConstants.S_ISREG(x.st_mode)&&x.st_ino!=0&&x.st_dev==y.st_dev&&x.st_ino==y.st_ino)return tree;
                }
            }
        }catch(Exception ignored){}
        return null;
    }
    static void remember(Context c,Uri tree){
        try{
            ContentResolver cr=c.getContentResolver();
            int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            cr.takePersistableUriPermission(tree,flags);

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
        String id=directoryId(tree);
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
