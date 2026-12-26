package app.hibiki;

import java.util.*;

/** One coordinator, priority admission. Lowering the limit never interrupts active work. */
final class LiveQueue<T> {
    interface Processor<T>{void run(T item,int index);}
    interface Budget{int limit(int active);}
    static final long PERIOD=300000;
    private final ArrayList<T> items=new ArrayList<>();
    private final ArrayList<Integer> order=new ArrayList<>();
    private final BitSet displaced=new BitSet();
    synchronized List<Integer> order(){return new ArrayList<>(order);}
    synchronized void reorder(List<Integer> ids){
        if(ids.size()!=items.size()||!new HashSet<>(ids).equals(new HashSet<>(order)))
            throw new IllegalArgumentException();
        order.clear();order.addAll(ids);
        // Yield only at safe boundaries. Keep the journal keyed by original task ID.
        displaced.clear();
        int slots=limit;
        for(int id:order){
            if(removed.get(id)||finished.get(id)||paused.get(id))continue;
            if(--slots<0&&started.get(id))displaced.set(id);
        }
        notifyAll();
    }
    private final Set<Thread> running=new LinkedHashSet<>();
    private final Set<Thread> parked=new HashSet<>();
    synchronized boolean excess(){
        if(running.size()<=limit)return false;
        Integer me=owners.get(Thread.currentThread());
        if(me==null)return false;
        int position=0;
        for(int id:order){
            if(id==me)return position>=limit;
            if(started.get(id))position++;
        }
        return false;
    }
    synchronized void awaitTurn()throws InterruptedException{
        Thread me=Thread.currentThread();
        try{
            while(!stopped&&excess()){
                checkpoint();
                parked.add(me);
                wait();
            }
            if(stopped)throw new InterruptedException();
            checkpoint();
        }finally{parked.remove(me);}
    }
    // Stable indices are shared with the journal. Never renumber other tasks on removal.
    private final BitSet paused=new BitSet(),removed=new BitSet(),finished=new BitSet(),
        started=new BitSet(),deferred=new BitSet();
    private final Map<Thread,Integer> owners=new HashMap<>();
    private boolean suspended;
    private final BitSet restart=new BitSet();
    synchronized void restart(int id){
        if(started.get(id))restart.set(id);
        finished.clear(id);
        notifyAll();
    }
    static final class Suspend extends InterruptedException {}
    synchronized void checkpoint()throws Suspend{
        Integer i=owners.get(Thread.currentThread());
        if(i!=null&&(suspended||restart.get(i)||displaced.get(i)||paused.get(i)||removed.get(i))){
            deferred.set(i);
            throw new Suspend();
        }
    }
    synchronized void pause(boolean value){suspended=value;notifyAll();}
    synchronized void pause(int i,boolean value){paused.set(i,value);notifyAll();}
    synchronized void remove(int i){
        removed.set(i);paused.clear(i);finished.clear(i);notifyAll();
    }
    synchronized boolean paused(){return suspended;}
    synchronized boolean paused(int i){return paused.get(i);}
    synchronized boolean removed(int i){return removed.get(i);}
    synchronized boolean finished(int i){return finished.get(i);}
    synchronized boolean started(int i){return started.get(i);}
    synchronized int visible(){return items.size()-removed.cardinality();}
    synchronized int ordinal(int i){int n=0;for(int id:order){if(!removed.get(id))n++;if(id==i)return n;}return n;}
    synchronized void markDone(int i){finished.set(i);}
    private int next(){
        if(!suspended)for(int i:order)
            if(!started.get(i)&&!finished.get(i)&&!paused.get(i)&&!removed.get(i))return i;
        return -1;
    }
    synchronized boolean idle(){return running.isEmpty()&&next()<0&&done()<visible()&&!stopped;}
    private int mode,limit=1;
    private long checkAt;
    private boolean closed,stopped;
    LiveQueue(int mode){setMode(mode);}
    synchronized void setMode(int value){
        mode=Math.max(0,Math.min(4,value));
        checkAt=0;
        if(mode!=0)limit=mode;
        notifyAll();
    }
    synchronized int mode(){return mode;}
    synchronized int limit(){return limit;}
    synchronized int active(){return running.size()-parked.size();}
    synchronized int done(){return finished.cardinality();}
    synchronized int size(){return items.size();}
    synchronized T get(int i){return items.get(i);}
    synchronized List<T> snapshot(){return new ArrayList<>(items);}
    synchronized boolean accepting(){return !closed&&!stopped;}
    synchronized boolean append(List<T> more){
        if(closed||stopped)return false;
        for(int id=items.size();id<items.size()+more.size();id++)order.add(id);
        items.addAll(more);notifyAll();return true;
    }
    synchronized void stop(){
        stopped=true;
        for(Thread t:running)t.interrupt();
        notifyAll();
    }
    static int estimate(int cores,double load,long availableMiB,int active,boolean translate,boolean hot){
        if(hot)return 1;
        int cpu=(int)Math.floor(Math.max(0,cores-load)/2.0)+active;
        int memory=active+(int)Math.floor((availableMiB-640)/(translate?1900.0:1050.0));
        return Math.max(1,Math.min(Math.min(4,Math.max(1,cores/2)),Math.min(cpu,memory)));
    }
    synchronized void run(Budget budget,Processor<T> work){
        while(true){
            if(running.isEmpty()){
                if(stopped||done()==visible()){closed=true;return;}
                if(idle())return;
            }
            long now=System.nanoTime()/1000000;
            if(mode==0&&(checkAt==0||now>=checkAt)){
                try{limit=Math.max(1,Math.min(4,budget.limit(active())));}
                catch(RuntimeException ignored){limit=1;}
                checkAt=now+PERIOD;notifyAll();
            }
            while(!stopped&&running.size()<limit&&next()>=0){
                final int index=next();
                started.set(index);
                final T item=items.get(index);
                Thread t=new Thread(()->{
                    try{work.run(item,index);}
                    finally{synchronized(LiveQueue.this){
                        running.remove(Thread.currentThread());owners.remove(Thread.currentThread());
                        started.clear(index);
                        if(!restart.get(index)&&!deferred.get(index)&&!removed.get(index))finished.set(index);
                        restart.clear(index);deferred.clear(index);displaced.clear(index);
                        LiveQueue.this.notifyAll();
                    }}
                },"subtitle-"+(index+1));
                running.add(t);owners.put(t,index);
                try{t.start();}catch(Throwable failure){running.remove(t);stop();}
            }
            if(stopped&&running.isEmpty()){closed=true;return;}
            try{wait(mode==0?Math.max(1,checkAt-now):0);}
            catch(InterruptedException e){stop();}
        }
    }
}
