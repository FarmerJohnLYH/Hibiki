package app.hibiki;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.IOException;
import java.util.*;

final class FolderVideos {
    final ArrayList<Uri> videos=new ArrayList<>(),folders=new ArrayList<>();
    final ArrayList<String> names=new ArrayList<>();
    int skipped,unreadable;
    boolean more;
    private static final String[] COLUMNS={Document.COLUMN_DISPLAY_NAME,Document.COLUMN_DOCUMENT_ID,Document.COLUMN_MIME_TYPE};
    static FolderVideos scan(Context context,Uri tree)throws IOException{
        FolderVideos batch=new FolderVideos();
        Queue<String> todo=new ArrayDeque<>();
        Set<String> visited=new HashSet<>();
        todo.add(DocumentsContract.getTreeDocumentId(tree));
        while(!todo.isEmpty()){
            String id=todo.remove();
            if(!visited.add(id))continue;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
            Uri folder=DocumentsContract.buildDocumentUriUsingTree(tree,id);
            Map<String,String> videos=new TreeMap<>();
            Set<String> outputs=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            try(Cursor c=context.getContentResolver().query(children,COLUMNS,null,null,null)){
                if(c==null)throw new IOException();
                while(c.moveToNext()){
                    String name=c.getString(0),child=c.getString(1),mime=c.getString(2);
                    if(name==null||child==null||name.contains("/")||name.startsWith("."))continue;
                    if(Document.MIME_TYPE_DIR.equals(mime))todo.add(child);
                    else if(name.toLowerCase(Locale.ROOT).endsWith(".srt"))outputs.add(name);
                    else if((mime!=null&&mime.startsWith("video/"))||
                        name.matches("(?i).+\\.(mp4|mkv|mov|avi|webm|3gp|flv|wmv|m4v|m2ts|ts|mpg|mpeg|rmvb|rm|asf|ogv|vob|mts|m2t|mxf|f4v|divx|3g2|3gpp|dv|wtv|nut|mpe|m2v|m1v|dat|ogm)"))
                        videos.put(name,child);
                }
            }catch(Exception e){
                if(visited.size()==1)throw new IOException("无法读取文件夹",e);
                batch.unreadable++;continue;
            }
            for(Map.Entry<String,String> file:videos.entrySet()){
                if(!outputs.add(FilesIO.subtitleName(file.getKey()))){batch.skipped++;continue;}
                if(batch.videos.size()==100){batch.more=true;return batch;}
                batch.names.add(file.getKey());batch.folders.add(folder);
                batch.videos.add(DocumentsContract.buildDocumentUriUsingTree(tree,file.getValue()));
            }
        }
        return batch;
    }
}
