package app.hibiki;

import java.util.*;
import java.util.concurrent.atomic.*;
public class PauseTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void await(java.util.function.BooleanSupplier condition)throws Exception{
        for(int n=0;n<500&&!condition.getAsBoolean();n++)Thread.sleep(2);
        check(condition.getAsBoolean());
    }
    public static void main(String[] args)throws Exception{
        for(int round=0;round<50;round++){
            LiveQueue<Integer> q=new LiveQueue<>(2);
            q.append(Arrays.asList(0,1,2,3));
            AtomicIntegerArray calls=new AtomicIntegerArray(5);
            AtomicBoolean finish=new AtomicBoolean();
            Runnable run=()->q.run(n->2,(v,index)->{
                try{
                    while(!finish.get()){
                        q.checkpoint();
                        calls.incrementAndGet(index);
                        Thread.sleep(1);
                    }
                }catch(LiveQueue.Suspend expected){}
                catch(InterruptedException error){throw new AssertionError(error);}
            });
            Thread thread=new Thread(run);thread.setDaemon(true);thread.start();
            await(()->calls.get(0)>0&&calls.get(1)>0);
            q.pause(0,true);
            await(()->calls.get(2)>0);
            int first=calls.get(0);
            q.remove(1);
            await(()->calls.get(3)>0);
            int second=calls.get(1);
            check(q.active()==2&&q.visible()==3&&q.done()==0);
            q.pause(true);thread.join(3000);
            check(q.idle()&&q.active()==0&&!thread.isAlive()&&q.accepting());
            q.append(Collections.singletonList(4));
            q.remove(3);
            q.pause(false);
            thread=new Thread(run);thread.setDaemon(true);thread.start();
            await(()->calls.get(4)>0);
            check(calls.get(0)==first&&calls.get(1)==second);
            q.pause(0,false);q.setMode(3);
            await(()->calls.get(0)>first);
            finish.set(true);thread.join(3000);
            check(!thread.isAlive()&&q.done()==3&&q.visible()==3&&!q.accepting());
        }
        System.out.println("50 cycles: queue + item pause/resume, slot reuse, removal and append OK");
    }
}
