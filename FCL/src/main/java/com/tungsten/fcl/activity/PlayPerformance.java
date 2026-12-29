package com.tungsten.fcl.activity;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;


/** Launcher defaults are chosen at launch. The graphics tier is independent of resolution. */
public final class PlayPerformance {
    public static final String VERSION = "Verity-6.0.0";
    private static final int[] DISTANCE = {2, 3, 4, 6};
    private static final int[] MAX_HEAP = {1280, 1792, 2304, 3072};
    private static final int MIB = 1024 * 1024;
    final int distance, heap;
    private final boolean compact;
    final boolean highRefresh;

    private PlayPerformance(int tier, int heap, boolean highRefresh) {
        compact = tier <= 1;
        distance = DISTANCE[tier];
        this.heap = heap;
        this.highRefresh = highRefresh;
    }

    static PlayPerformance read(Context context) {
        ActivityManager am = context.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        long total = info.totalMem / MIB;
        int ram = total <= 4608 ? 0 : total <= 6656 ? 1 : total <= 9216 ? 2 : 3;
        int tier = ram;
        int cores = Runtime.getRuntime().availableProcessors();
        // Capability hints only. Do not start an extra GL context to probe a driver.
        int gles = am.getDeviceConfigurationInfo().reqGlEsVersion;
        if (am.isLowRamDevice() || cores <= 2 || (gles > 0 && gles < 0x30000)) tier = 0;
        else if (cores <= 4 || (gles > 0 && gles < 0x30001)) tier = Math.min(tier, 1);
        else if (cores < 8 || gles < 0x30002) tier = Math.min(tier, 2);

        // Keep the Android low-memory threshold and space for native textures, JVM and UI.
        long spare = info.availMem / MIB - Math.max(384L, info.threshold / MIB);
        int heap = (int) Math.max(1024, Math.min(MAX_HEAP[ram], (spare * 3 / 4 / 64) * 64));
        if (info.lowMemory || heap < 1216) tier = 0;
        else if (heap < 1536) tier = Math.min(tier, 1);
        else if (heap < 2048) tier = Math.min(tier, 2);
        PowerManager power = context.getSystemService(PowerManager.class);
        boolean warm = thermal(power) >= PowerManager.THERMAL_STATUS_MODERATE || power.isPowerSaveMode();
        if (warm) tier = Math.max(0, tier - 1);
        return new PlayPerformance(tier, heap, tier >= 2 && !warm);
    }

    public static boolean compactEffects(Context context) { return read(context).compact; }

    public static int heapMiB(Context context) {
        return read(context).heap;
    }

    private static int thermal(PowerManager power) {
        try { return power.getCurrentThermalStatus(); }
        catch (RuntimeException unsupported) { return PowerManager.THERMAL_STATUS_NONE; }
    }

    /** Limit high-refresh requests when hot. Never resize the user's framebuffer. */
    static final class ThermalMonitor {
        private final PowerManager power;
        private long nextCheck;
        private boolean hot;

        ThermalMonitor(Context context) {
            power = context.getSystemService(PowerManager.class);
        }

        void reset() { nextCheck = 0; }
        boolean hot() { return hot; }
        boolean changed() {
            long now = SystemClock.uptimeMillis();
            if (now < nextCheck) return false;
            nextCheck = now + 2000;
            boolean wasHot = hot;
            hot = thermal(power) >= PowerManager.THERMAL_STATUS_MODERATE;
            return wasHot != hot;
        }
    }
}
