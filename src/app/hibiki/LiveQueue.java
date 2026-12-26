package app.hibiki;

import java.util.*;

/** One coordinator, FIFO admission. Lowering the limit never interrupts active work. */
final class LiveQueue<T> {
    interface Processor<T>{void run(T item,int index);}
    interface Budget{int limit(int active);}
    static final long PERIOD=300000;
    private final ArrayList<T> items=new ArrayList<>();
    private final Set<Thread> running=new LinkedHashSet<>();
    private final Set<Thread> parked=new HashSet<>();
    synchronized boolean excess(){
        int position=0;
        for(Thread t:running){
            if(t==Thread.currentThread())return position>=limit;
            position++;
        }
        return false;
    }
    synchronized void awaitTurn()throws InterruptedException{
        Thread me=Thread.currentThread();
        try{
            while(!stopped&&excess()){
                parked.add(me);
                wait();
            }
            if(stopped)throw new InterruptedException();
        }finally{parked.remove(me);}
    }
    private int next,mode,limit=1;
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
    synchronized int done(){return next-running.size();}
    synchronized int size(){return items.size();}
    synchronized T get(int i){return items.get(i);}
    synchronized List<T> snapshot(){return new ArrayList<>(items);}
    synchronized boolean accepting(){return !closed&&!stopped;}
    synchronized boolean append(List<T> more){
        if(closed||stopped)return false;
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
            if((stopped||next==items.size())&&running.isEmpty()){closed=true;return;}
            long now=System.nanoTime()/1000000;
            if(mode==0&&(checkAt==0||now>=checkAt)){
                try{limit=Math.max(1,Math.min(4,budget.limit(active())));}
                catch(RuntimeException ignored){limit=1;}
                checkAt=now+PERIOD;notifyAll();
            }
            while(!stopped&&running.size()<limit&&next<items.size()){
                final int index=next++;
                final T item=items.get(index);
                Thread t=new Thread(()->{
                    try{work.run(item,index);}
                    finally{synchronized(LiveQueue.this){
                        running.remove(Thread.currentThread());
                        LiveQueue.this.notifyAll();
                    }}
                },"subtitle-"+(index+1));
                running.add(t);
                try{t.start();}catch(Throwable failure){running.remove(t);stop();}
            }
            if(stopped&&running.isEmpty()){closed=true;return;}
            try{wait(mode==0?Math.max(1,checkAt-now):0);}
            catch(InterruptedException e){stop();}
        }
    }
}
