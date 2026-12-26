package app.hibiki;
import android.app.ActivityManager;
import android.content.Context;
import android.os.*;
import java.io.*;

final class LoadBudget implements LiveQueue.Budget {
    private final Context context;
    private final boolean translate;
    private long lastTime,lastCpu;
    LoadBudget(Context context,boolean translate){this.context=context;this.translate=translate;}
    public int limit(int active){
        ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(mem);
        boolean hot=Build.VERSION.SDK_INT>=29&&context.getSystemService(PowerManager.class)
                .getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE;
        int cores=Runtime.getRuntime().availableProcessors();
        long now=SystemClock.elapsedRealtime(),cpu=android.os.Process.getElapsedCpuTime();
        double load=lastTime>0&&now>lastTime?(cpu-lastCpu)/(double)(now-lastTime):cores*.25;
        lastTime=now;lastCpu=cpu;
        // Some Android builds do not expose the system run queue to apps.
        try(BufferedReader r=new BufferedReader(new FileReader("/proc/loadavg"))){
            load=Double.parseDouble(r.readLine().split(" ")[0]);
        }catch(Exception ignored){}
        return LiveQueue.estimate(cores,load,(mem.availMem-mem.threshold)>>20,active,translate,hot||mem.lowMemory);
    }
}
