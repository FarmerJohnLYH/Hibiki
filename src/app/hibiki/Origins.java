package app.hibiki;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Local content matches only, never infer authorship from a file name. */
final class Origins {
    private static String digest(InputStream in,long limit)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[131072];
        for(int n;(n=in.read(buf))!=-1;){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if((limit-=n)<0)throw new IOException();
            hash.update(buf,0,n);
        }
        StringBuilder s=new StringBuilder();
        for(byte b:hash.digest())s.append(Integer.toHexString(256+(b&255)).substring(1));
        return s.toString();
    }
    static String external(Context c)throws Exception{
        try(InputStream in=new FileInputStream(Models.current(c))){
            return "自带 GGUF · "+digest(in,Long.MAX_VALUE).substring(0,12);
        }
    }
    static synchronized void record(Context c,String text,String model){
        try{
            String hash=digest(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),Long.MAX_VALUE);
            android.content.SharedPreferences prefs=c.getSharedPreferences("subtitle_sources",0);
            String old=prefs.getString(hash,model);
            prefs.edit().putString(hash,old.equals(model)?model:"多条模型记录").commit();
        }catch(Exception ignored){}
    }
    static String existing(Context c,Uri tree,String name)throws Exception{
        if(Uri.EMPTY.equals(tree)){
            Uri entry=Downloads.find(c,name);
            return entry==null?null:identify(c,entry);
        }
        String root=FilesIO.directoryId(tree);
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);
        String[] cols={Document.COLUMN_DISPLAY_NAME,Document.COLUMN_DOCUMENT_ID};
        try(Cursor cur=c.getContentResolver().query(children,cols,null,null,null)){
            if(cur==null)throw new IOException("无法查看输出目录");
            while(cur.moveToNext()){
                if(!name.equalsIgnoreCase(cur.getString(0)))continue;
                Uri file=DocumentsContract.buildDocumentUriUsingTree(tree,cur.getString(1));
                return identify(c,file);
            }
        }
        return null;
    }
    private static String identify(Context c,Uri file){
                try(InputStream in=c.getContentResolver().openInputStream(file)){
                    String hash=digest(in,32L<<20);
                    String model=c.getSharedPreferences("subtitle_sources",0).getString(hash,null);
                    if(model!=null)return "内容匹配本机记录 · "+model;
                }catch(Exception ignored){}
        return "来源未确认";
    }
}
