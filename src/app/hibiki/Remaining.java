package app.hibiki;

/** Monotonic estimate, based on completed media or translated source characters. */
final class Remaining {
    private volatile long deadline;
    private volatile boolean phaseOnly,active;
    void start(){active=true;deadline=0;}
    void stop(){active=false;}
    void update(long now,long elapsed,long done,long total,long downstream){
        if(done<=0||elapsed<=0||total<=done){deadline=0;return;}
        phaseOnly=downstream<0;
        long left=Math.round((total-done)*(double)elapsed/done)+Math.max(0,downstream);
        deadline=now+left;
    }
    String label(long now){
        if(!active)return "";
        long end=deadline;
        if(end<=now)return "剩余时间估算中";
        long seconds=(end-now+999)/1000;
        String value=seconds<60?seconds+" 秒":seconds<3600?(seconds+59)/60+" 分钟":
            seconds/3600+" 小时 "+seconds%3600/60+" 分钟";
        return (phaseOnly?"识别阶段还需约 ":"预计剩余 ")+value;
    }
}
