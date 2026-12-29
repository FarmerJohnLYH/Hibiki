package app.hibiki;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.io.File;
import java.util.*;

/** Private task journal. PCM offsets and the corresponding raw cues commit together. */
final class ResumeStore {
    private final SQLiteDatabase db;
    static File file(Context c){return new File(c.getNoBackupFilesDir(),"queue-v1.db");}
    ResumeStore(Context c){
        db=SQLiteDatabase.openOrCreateDatabase(file(c),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS completions(id INTEGER PRIMARY KEY,seq INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS recent(flags INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS units(id INTEGER PRIMARY KEY,duration INTEGER,kind INTEGER,total INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS priority(id INTEGER PRIMARY KEY,rank_no INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS language(id INTEGER PRIMARY KEY,choice INTEGER,dirty INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS paused(id INTEGER PRIMARY KEY)");
        db.execSQL("CREATE TABLE IF NOT EXISTS session(flags INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS task(id INTEGER PRIMARY KEY,source TEXT,folder TEXT,title TEXT,result INTEGER DEFAULT 0,status TEXT DEFAULT '',samples INTEGER DEFAULT 0,complete INTEGER DEFAULT 0,en INTEGER,stamp TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS cue(task INTEGER,kind INTEGER,num INTEGER,a INTEGER,b INTEGER,body TEXT,PRIMARY KEY(task,kind,num))");
    }
    void close(){db.close();}
    private void write(Runnable block){
        db.beginTransaction();
        try{block.run();db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    int flags(){
        try(Cursor cur=db.rawQuery("SELECT flags FROM session",null)){return cur.moveToFirst()?cur.getInt(0):-1;}
    }
    private void clear(){
        db.delete("completions",null,null);
        db.delete("recent",null,null);db.delete("units",null,null);
        db.delete("language",null,null);db.delete("priority",null,null);db.delete("paused",null,null);db.delete("session",null,null);db.delete("cue",null,null);db.delete("task",null,null);
    }
    // Keep one completed playlist for playback, without retaining subtitle bodies.
    void archive(){
        write(()->{
            db.delete("recent",null,null);
            db.execSQL("INSERT INTO recent SELECT flags FROM session");
            db.delete("session",null,null);
            db.delete("cue",null,null);
            db.delete("units",null,null);
        });
    }
    int recent(){
        try(Cursor c=db.rawQuery("SELECT flags FROM recent",null)){return c.moveToFirst()?c.getInt(0):-1;}
    }
    void units(int id,long duration,int kind,int total){
        db.execSQL("INSERT OR REPLACE INTO units VALUES(?,?,?,?)",new Object[]{id,duration,kind,total});
    }
    void finish(){write(this::clear);}
    void begin(int flags,List<Job.Item> items){
        write(()->{
            clear();
            db.execSQL("INSERT INTO session VALUES(?)",new Object[]{flags});
            insert(0,items);
        });
    }
    private void insert(int start,List<Job.Item> items){
        for(Job.Item item:items){
            if(item.language>=0)db.execSQL("INSERT INTO language VALUES(?,?,0)",new Object[]{start,item.language});
            db.execSQL("INSERT INTO task(id,source,folder,title) VALUES(?,?,?,?)",
            new Object[]{start++,item.input.toString(),item.folder.toString(),item.title});
        }
    }
    void append(int start,List<Job.Item> items){write(()->insert(start,items));}
    List<Job.Item> items(boolean srt){
        List<Job.Item> list=new ArrayList<>();
        try(Cursor cur=db.rawQuery("SELECT source,folder,title,result,status,samples,(SELECT count(*) FROM cue WHERE task=id AND kind>0),(SELECT seq FROM completions WHERE completions.id=task.id) FROM task ORDER BY id",null)){
            while(cur.moveToNext()){
                Job.Item it=new Job.Item(Uri.parse(cur.getString(0)),Uri.parse(cur.getString(1)),cur.getString(2),srt);
                it.result=cur.getInt(3);it.sequence=cur.getLong(7);
                if(it.result!=0||cur.getString(4).startsWith("失败"))it.status=cur.getString(4);
                else if(cur.getInt(6)>0)it.status="等待续译 · "+cur.getInt(6)+" 条已译";
                else if(cur.getLong(5)>0)it.status="等待继续 · "+Job.clock(cur.getLong(5)/16);
                list.add(it);
            }
        }
        return list;
    }
    String position(int id){
        try(Cursor c=db.rawQuery("SELECT samples,(SELECT count(*) FROM cue WHERE task=id AND kind>0) FROM task WHERE id=?",new String[]{""+id})){
            if(c.moveToFirst()){
                if(c.getInt(1)>0)return "等待续译 · "+c.getInt(1)+" 条已译";
                if(c.getLong(0)>0)return "等待继续 · "+Job.clock(c.getLong(0)/16);
            }
        }
        return "等待中";
    }
    void failed(int id,String reason){
        write(()->{
            pause(id,true);
            db.execSQL("UPDATE task SET status=? WHERE id=?",new Object[]{reason,id});
        });
    }
    void retry(int id){
        write(()->{
            pause(id,false);
            db.execSQL("UPDATE task SET status='' WHERE id=?",new Object[]{id});
        });
    }
    void pause(int id,boolean value){
        if(value)db.execSQL("INSERT OR IGNORE INTO paused VALUES(?)",new Object[]{id});
        else db.delete("paused","id=?",new String[]{""+id});
    }
    void bulk(List<Integer> ids,boolean retry){
        write(()->{
            for(int id:ids){
                if(retry){
                    pause(id,false);
                    db.execSQL("UPDATE task SET status='' WHERE id=? AND result=0",new Object[]{id});
                }else erase(id);
            }
        });
    }
    void remove(int id){write(()->erase(id));}
    private void erase(int id){
            pause(id,false);
            db.execSQL("UPDATE task SET result=3,source='',folder='',title='',status='',stamp=NULL WHERE id=?",new Object[]{id});
            db.delete("cue","task=?",new String[]{""+id});
            db.delete("completions","id=?",new String[]{""+id});
    }
    void changeLanguage(int id,int choice){
        // The old worker may still commit a segment. Invalidate it on the next admission.
        db.execSQL("INSERT OR REPLACE INTO language VALUES(?,?,1)",new Object[]{id,choice});
    }
    void prepareLanguage(int id){
        write(()->{
            String[] args={""+id};
            try(Cursor c=db.rawQuery("SELECT dirty FROM language WHERE id=?",args)){
                if(!c.moveToFirst()||c.getInt(0)==0)return;
            }
            db.delete("cue","task=?",args);
            db.delete("units","id=?",args);
            db.execSQL("UPDATE task SET samples=0,complete=0,en=NULL,stamp=NULL,status='' WHERE id=?",args);
            db.execSQL("UPDATE language SET dirty=0 WHERE id=?",args);
        });
    }
    void saveOrder(List<Integer> ids){
        write(()->{
            db.delete("priority",null,null);
            int rank=0;
            for(int id:ids)db.execSQL("INSERT INTO priority VALUES(?,?)",new Object[]{id,rank++});
        });
    }
    void restoreControls(LiveQueue<Job.Item> q){
        List<Integer> ids=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT task.id FROM task LEFT JOIN priority ON task.id=priority.id ORDER BY priority.rank_no IS NULL,priority.rank_no,task.id",null)){
            while(c.moveToNext())ids.add(c.getInt(0));
        }
        q.reorder(ids);
        int flags=flags();
        if(flags<0)flags=recent();
        // Derive progress only from committed segments and cues, never from a live UI percentage.
        try(Cursor c=db.rawQuery("SELECT task.id,duration,samples,complete,total,"+
                "(SELECT count(*) FROM cue WHERE cue.task=task.id AND cue.kind=units.kind) "+
                "FROM task JOIN units ON task.id=units.id WHERE task.result=0",null)){
            while(c.moveToNext()){
                Remaining eta=q.get(c.getInt(0)).eta;
                eta.duration=c.getLong(1);
                int weight=(flags&2)!=0?99:55;
                if(c.getInt(4)>0){
                    int start=(flags&4)!=0?0:55;
                    eta.percent=start+(int)Math.min(98-start,(98-start)*c.getLong(5)/c.getInt(4));
                }else if(c.getInt(3)!=0)eta.percent=weight;
                else if(eta.duration>0)eta.percent=(int)Math.min(weight,weight*(c.getLong(2)/16)/eta.duration);
            }
        }
        try(Cursor c=db.rawQuery("SELECT task.id,choice,en,dirty FROM task LEFT JOIN language ON task.id=language.id",null)){
            while(c.moveToNext()){
                Job.Item item=q.get(c.getInt(0));
                item.language=c.isNull(1)?((flags&1)!=0?0:(flags&8)!=0?2:1):c.getInt(1);
                if(c.getInt(3)!=0){item.status="等待中";item.eta.reset();}
                else if(!c.isNull(2))item.detected=c.getInt(2)+1;
            }
        }
        for(int i=0;i<q.size();i++){
            if(q.get(i).result==3)q.remove(i);
            else if(q.get(i).result!=0)q.markDone(i);
        }
        try(Cursor c=db.rawQuery("SELECT id FROM paused",null)){
            while(c.moveToNext()){
                int id=c.getInt(0);
                if(id<0)q.pause(true);
                else if(id<q.size()&&!q.removed(id)&&!q.finished(id))q.pause(id,true);
            }
        }
    }
    void completed(int id,Job.Item it){
        write(()->{
            db.execSQL("UPDATE task SET result=?,status=? WHERE id=? AND result!=3",new Object[]{it.result,it.status,id});
            db.execSQL("INSERT OR REPLACE INTO completions SELECT id,? FROM task WHERE id=? AND result IN (1,2)",new Object[]{it.sequence,id});
        });
    }
    static final class Point {
        long samples;
        boolean complete;
        Boolean english;
        String stamp;
    }
    Point point(int id){
        Point p=new Point();
        try(Cursor c=db.rawQuery("SELECT samples,complete,en,stamp FROM task WHERE id=?",new String[]{""+id})){
            if(!c.moveToFirst())throw new IllegalStateException("缺少队列记录");
            p.samples=c.getLong(0);p.complete=c.getInt(1)!=0;
            if(!c.isNull(2))p.english=c.getInt(2)!=0;
            p.stamp=c.getString(3);
        }
        return p;
    }
    void identify(int id,boolean english,String stamp){
        db.execSQL("UPDATE task SET en=?,stamp=? WHERE id=?",new Object[]{english?1:0,stamp,id});
    }
    List<Cue> cues(int id,int kind){
        ArrayList<Cue> rows=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT a,b,body FROM cue WHERE task=? AND kind=? ORDER BY num",new String[]{""+id,""+kind})){
            while(c.moveToNext())rows.add(new Cue(c.getLong(0),c.getLong(1),c.getString(2)));
        }
        return rows;
    }
    void cue(int id,int kind,int num,Cue cue){
        db.execSQL("INSERT OR REPLACE INTO cue VALUES(?,?,?,?,?,?)",new Object[]{id,kind,num,cue.startMs,cue.endMs,cue.text});
    }
    void segment(int id,long samples,int start,List<Cue> cues,boolean complete){
        write(()->{
            int n=start;
            for(Cue cue:cues)cue(id,0,n++,cue);
            db.execSQL("UPDATE task SET samples=?,complete=? WHERE id=?",new Object[]{samples,complete?1:0,id});
        });
    }
}
