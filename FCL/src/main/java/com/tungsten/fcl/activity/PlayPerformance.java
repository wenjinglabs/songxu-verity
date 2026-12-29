package com.tungsten.fcl.activity;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import org.lwjgl.glfw.CallbackBridge;

/** Launcher defaults are chosen at launch. Adaptive changes never write the player's files. */
public final class PlayPerformance {
    public static final String VERSION = "Verity-6.0.0";
    private static final int[] TARGET = {400, 480, 600, 720};
    private static final int[] DISTANCE = {2, 3, 4, 6};
    private static final int[] MAX_HEAP = {1280, 1792, 2304, 3072};
    private static final int MIB = 1024 * 1024;
    final int height, distance, heap;
    final boolean highRefresh;

    private PlayPerformance(int tier, int heap, boolean highRefresh) {
        height = TARGET[tier];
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

    public static boolean compactEffects(Context context) { return read(context).height <= 480; }

    public static int heapMiB(Context context) {
        return read(context).heap;
    }

    private static int thermal(PowerManager power) {
        try { return power.getCurrentThermalStatus(); }
        catch (RuntimeException unsupported) { return PowerManager.THERMAL_STATUS_NONE; }
    }

    /** Count presented TextureView frames. The native FPS counter resets on read and belongs to the HUD. */
    static final class Adaptive {
        private final PowerManager power;
        private final double original;
        private double current;
        private int frames, slow, fast, warm;
        private long start, cooldown;
        private boolean hot;
        private boolean manual;

        Adaptive(Context context, double scale) {
            power = context.getSystemService(PowerManager.class);
            original = current = scale;
        }

        void reset() {
            frames = slow = fast = warm = 0;
            start = 0;
        }

        boolean hot() { return hot; }

        // Only called on the UI thread. Never measure loading screens, pauses or background time.
        double frame(double scale, int shortSide, boolean active) {
            if (Math.abs(scale - current) > 0.0001) manual = true;
            if (!active || !CallbackBridge.isGrabbing() || shortSide <= 0) {
                if (start != 0) reset();
                return scale;
            }
            long now = SystemClock.uptimeMillis();
            if (start == 0 || now - start > 4000) {
                reset();
                start = now;
                return scale;
            }
            ++frames;
            long elapsed = now - start;
            if (elapsed < 2000) return scale;
            double fps = frames * 1000.0 / elapsed;
            start = now;
            frames = 0;
            int status = thermal(power);
            boolean heating = status >= PowerManager.THERMAL_STATUS_MODERATE;
            if (heating) hot = true;
            else if (status <= PowerManager.THERMAL_STATUS_LIGHT) hot = false;
            if (manual || now < cooldown) return scale;
            slow = fps < 24 ? slow + 1 : 0;
            fast = fps >= 36 && !hot ? fast + 1 : 0;
            warm = heating ? warm + 1 : 0;
            double floor = Math.min(original, 360.0 / shortSide);
            double next = current;
            if (status >= PowerManager.THERMAL_STATUS_SEVERE) next = floor;
            else if (slow >= 3 || warm >= 3) next = Math.max(floor, current - 60.0 / shortSide);
            else if (fast >= 15) next = Math.min(original, current + 60.0 / shortSide);
            if (Math.abs(next - current) * shortSide < 1) return scale;
            cooldown = now + (next < current ? 10000 : 6000);
            current = next;
            reset();
            return current;
        }
    }
}
