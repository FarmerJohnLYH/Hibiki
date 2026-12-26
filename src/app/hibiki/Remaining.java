package app.hibiki;

/** Durations are milliseconds. Keep progress when a worker yields its slot. */
final class Remaining {
    volatile int percent;
    volatile long duration;
    volatile double cost;
    private volatile long deadline;
    private volatile boolean active;
    void start(){active=true;deadline=0;}
    void stop(){active=false;}
    void reset(){stop();percent=0;cost=0;}
    void update(long now,long elapsed,long done,long total,long downstream){
        if(done<=0||elapsed<=0||total<done){deadline=0;return;}
        long left=Math.round((total-done)*(double)elapsed/done)+downstream;
        deadline=now+Math.max(1000,left);
    }
    long left(long now){return active?Math.max(0,deadline-now):0;}
    static String format(long ms){
        if(ms<=0)return "剩余时间估算中";
        long seconds=(ms+999)/1000;
        long minutes=(seconds+59)/60;
        return "预计剩余 "+(seconds<60?seconds+" 秒":minutes<60?minutes+" 分钟":
            minutes/60+" 小时"+(minutes%60==0?"":" "+minutes%60+" 分钟"));
    }
    String label(long now){return active?format(left(now)):"";}

    static final class Total {
        private final long[] lanes;
        private double weight,completed;
        private boolean unknown;
        int held;
        Total(int limit){lanes=new long[limit];}
        void add(long duration,int percent,long left,boolean paused){
            weight+=duration;
            completed+=duration*(double)percent;
            if(percent>=100)return;
            if(paused){held++;return;}
            if(left<=0){unknown=true;return;}
            int first=0;
            for(int i=1;i<lanes.length;i++)if(lanes[i]<lanes[first])first=i;
            lanes[first]+=left;
        }
        int percent(){return weight==0?0:(int)(completed/weight);}
        long left(){
            if(unknown)return 0;
            long end=0;
            for(long lane:lanes)end=Math.max(end,lane);
            return end;
        }
    }
}
