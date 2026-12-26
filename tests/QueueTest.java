package app.hibiki;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class QueueTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void await(java.util.function.BooleanSupplier condition)throws Exception{
        for(int i=0;i<400&&!condition.getAsBoolean();i++)Thread.sleep(5);
        check(condition.getAsBoolean());
    }
    public static void main(String[] args)throws Exception{
        check(LiveQueue.estimate(8,0,12000,0,true,false)==4);
        check(LiveQueue.estimate(8,0,12000,0,true,true)==1);
        check(LiveQueue.estimate(8,1,2000,0,true,false)==1);
        check(LiveQueue.estimate(8,6,9000,0,true,false)==1);
        check(LiveQueue.estimate(8,3,3400,0,false,false)==2);
        check(LiveQueue.PERIOD==300000);
        Remaining eta=new Remaining();
        eta.start();check(eta.label(100).contains("估算"));
        eta.update(1000,10000,20,100,0);
        check(eta.label(1000).equals("预计剩余 40 秒"));
        check(eta.label(31000).contains("10 秒"));
        eta.update(1000,10000,20,100,50000);
        check(eta.label(1000).equals("预计剩余 2 分钟"));
        eta.stop();check(eta.label(1000).isEmpty());
        Remaining.Total total=new Remaining.Total(2);
        total.add(50,35,18,false);total.add(30,80,7,false);
        total.add(20,0,10,false);total.add(45,0,22,false);total.add(15,0,0,true);
        check(total.left()==39&&total.percent()==25&&total.held==1);
        check(Remaining.format(3599999).equals("预计剩余 1 小时"));
        for(int round=0;round<30;round++){
            LiveQueue<Integer> q=new LiveQueue<>(0);
            AtomicInteger samples=new AtomicInteger();
            Semaphore permits=new Semaphore(0);
            Set<Integer> seen=ConcurrentHashMap.newKeySet();
            AtomicInteger interrupts=new AtomicInteger();
            q.append(Arrays.asList(1,2));
            Thread worker=new Thread(()->q.run(n->{samples.incrementAndGet();return 1;},(item,i)->{
                seen.add(item);
                try{permits.acquire();}catch(InterruptedException e){interrupts.incrementAndGet();}
            }));
            worker.start();
            await(()->seen.size()==1);
            check(seen.contains(1));q.append(Arrays.asList(3,4,5,6,7));
            q.setMode(4);await(()->seen.size()==4);
            check(q.active()==4&&seen.containsAll(Arrays.asList(1,2,3,4)));
            q.setMode(1);permits.release(3);await(()->q.active()==1);
            check(seen.size()==4);
            permits.release();await(()->seen.size()==5);
            check(seen.contains(5)&&q.active()==1);
            permits.release(3);worker.join(2000);
            check(!worker.isAlive()&&q.done()==7&&seen.size()==7&&interrupts.get()==0);
            check(samples.get()==1&&!q.append(Arrays.asList(8)));
        }
        for(int round=0;round<30;round++){
            LiveQueue<Integer> manual=new LiveQueue<>(0);
            manual.append(Arrays.asList(1,2,3,4));
            AtomicIntegerArray hits=new AtomicIntegerArray(4);
            AtomicBoolean finish=new AtomicBoolean();
            Thread coordinator=new Thread(()->manual.run(active->3,(v,index)->{
                try{
                    while(!finish.get()){
                        manual.awaitTurn();
                        hits.incrementAndGet(index);
                        Thread.sleep(2);
                    }
                }catch(InterruptedException error){throw new AssertionError(error);}
            }));
            coordinator.setDaemon(true);coordinator.start();
            await(()->hits.get(2)>0);
            manual.setMode(2);
            await(()->manual.active()==2);
            int paused=hits.get(2),first=hits.get(0),second=hits.get(1);
            await(()->hits.get(0)>first&&hits.get(1)>second);
            check(hits.get(2)==paused&&hits.get(3)==0&&manual.done()==0);
            manual.setMode(3);await(()->hits.get(2)>paused);
            finish.set(true);coordinator.join(2000);
            check(!coordinator.isAlive()&&manual.done()==4);
        }
        System.out.println("30 x auto 3 -> manual 2 -> manual 3: pause and resume passed");
        LiveQueue<Integer> q=new LiveQueue<>(2);
        q.append(Arrays.asList(1,2,3,4));
        Thread worker=new Thread(()->q.run(n->1,(v,i)->{
            try{Thread.sleep(10000);}catch(InterruptedException e){}
        }));
        worker.start();await(()->q.active()==2);q.stop();worker.join(2000);
        check(!worker.isAlive()&&q.done()==2);
        System.out.println("FIFO, append, 1-4 resizing, cancellation, budget and ETA passed");
    }
}
