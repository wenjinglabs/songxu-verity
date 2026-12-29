package cn.songxu.verity.display;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import varmite.verity.client.DynamicLightManager.Beam;

/** Render thread only. A cache hit must imply the same center blocks as Verity. */
public final class LightBudget {
    private static final boolean COMPACT = Boolean.getBoolean("songxu.compactEffects");
    private static final boolean DISABLED = Boolean.getBoolean("songxu.disableLightCache");
    private static WeakReference<Object> level = new WeakReference<>(null);
    private static List<Beam> previous;
    private static int[] centers = new int[96];
    private static int used;
    private static long sampled;

    private LightBudget() {}

    public static boolean skip(Object world, List<Beam> beams, long lastRefresh) {
        if (DISABLED) return false;
        if (level.get() != world) {
            level = new WeakReference<>(world);
            previous = null;
            used = 0;
            sampled = 0;
        }
        long now = System.currentTimeMillis();
        // Do not advance our snapshot while the mod would still be throttled.
        if (now - lastRefresh < 50) return true;
        boolean sameCount = previous != null && previous.size() == beams.size();
        if (sameCount && (beams.isEmpty() || previous.equals(beams))) return true;
        if (sameCount && now >= sampled && now - sampled < (COMPACT ? 75 : 50)) return true;
        sampled = now;
        boolean same = sameCount;
        int i = 0;
        for (int k = 0; k < beams.size(); k++) {
            Beam beam = beams.get(k);
            Vec3 a = beam.start(), b = beam.end();
            double length = a.m_82554_(b);
            if (!(length >= 0 && length <= 32)) { previous = null; return false; }
            Vec3 dir = b.m_82546_(a).m_82541_();
            for (int t = 0; t <= length; t++) {
                if (i + 3 > centers.length) centers = Arrays.copyOf(centers, centers.length * 2);
                int x = (int)Math.floor(a.f_82479_ + dir.f_82479_ * t);
                int y = (int)Math.floor(a.f_82480_ + dir.f_82480_ * t);
                int z = (int)Math.floor(a.f_82481_ + dir.f_82481_ * t);
                if (same && (centers[i] != x || centers[i+1] != y || centers[i+2] != z)) same = false;
                centers[i++] = x;
                centers[i++] = y;
                centers[i++] = z;
            }
        }
        same &= i == used;
        used = i;
        previous = beams; // Verity 6.0 creates a fresh ArrayList of immutable beams per tick.
        return same;
    }
}
