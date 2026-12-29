package app.hibiki;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** A single pending export. Private, excluded from backup, and removed on save or discard. */
final class Draft {
    private static AtomicFile file(Context c){
        return new AtomicFile(new File(c.getNoBackupFilesDir(),"pending.srt"));
    }
    static synchronized void keep(Context c,String filename,String body){
        FileOutputStream stream=null;
        try{
            AtomicFile f=file(c);
            stream=f.startWrite();
            DataOutputStream data=new DataOutputStream(new BufferedOutputStream(stream));
            data.writeUTF(filename);
            byte[] raw=body.getBytes(StandardCharsets.UTF_8);
            data.writeInt(raw.length);
            data.write(raw);
            data.flush();
            f.finishWrite(stream);
        }catch(Exception e){
            if(stream!=null)try{file(c).failWrite(stream);}catch(Exception ignored){}
        }
    }
    static synchronized void discard(Context c){
        try{file(c).delete();}catch(Exception ignored){}
    }
    static synchronized void restore(Context c){
        if(Job.state!=Job.IDLE||Job.worker!=null)return;
        if(load(c)){
            Job.msg="上次生成的字幕还没保存。";
            Job.state=Job.READY;
        }
    }
    static synchronized boolean load(Context c){
        try(DataInputStream data=new DataInputStream(new BufferedInputStream(file(c).openRead()))){
            String name=data.readUTF();
            int size=data.readInt();
            if(size<=0||size>(8<<20)||!name.endsWith(".srt"))return false;
            byte[] buf=new byte[size];
            data.readFully(buf);
            Job.name=name;Job.body=new String(buf,StandardCharsets.UTF_8);
            return true;
        }catch(Exception ignored){return false;}
    }
}
