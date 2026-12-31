package tv.kino.app;

import android.app.ActivityManager;
import android.content.Context;

/** Automatic budgets. The user can always request the light UI. */
enum DeviceTier {
    LIGHT("Лёгкий",384,12,20,0),
    NORMAL("Обычный",2048,24,32,15000),
    HIGH("Расширенный",4096,36,40,25000);

    final String label;
    final int imageKiB,bufferMiB,maxSeconds,idleMs;
    DeviceTier(String label,int imageKiB,int bufferMiB,int maxSeconds,int idleMs){
        this.label=label;this.imageKiB=imageKiB;this.bufferMiB=bufferMiB;
        this.maxSeconds=maxSeconds;this.idleMs=idleMs;
    }
    static DeviceTier detect(Context context){
        ActivityManager am=context.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        if(am.isLowRamDevice() || info.totalMem<(1280L<<20) || am.getMemoryClass()<=96)return LIGHT;
        if(info.totalMem>=(2800L<<20) && am.getMemoryClass()>=192 &&
                Runtime.getRuntime().availableProcessors()>=4)return HIGH;
        return NORMAL;
    }
}
