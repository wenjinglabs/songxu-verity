package cn.songxu.verity.display;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Render thread owns selection. The worker only reads a completed, immutable CPU mesh. */
public final class DemonDetail {
    private static final boolean DISABLED = Boolean.getBoolean("songxu.disableDemonLod");
    private static final Map<Entity,Integer> previous = new WeakHashMap<>();
    private static Build cache;

    private DemonDetail() {}

    public static int select(Entity entity) {
        if (DISABLED) return 0;
        Minecraft mc = Minecraft.m_91087_();
        if (mc.f_91073_ == null || mc.f_91080_ != null) return 0;
        // Measure from the active camera, not the player's feet. Bias zoomed shots
        // towards finer geometry; never simplify within six blocks.
        double distance = mc.m_91290_().m_114471_(entity);
        float projection = Math.abs(RenderSystem.getProjectionMatrix().m11());
        if (!Double.isFinite(distance) || !(projection > 0)) return 0;
        double zoom = Math.max(1, projection / 1.43);
        int tier = tier(distance / (zoom * zoom), previous.getOrDefault(entity,-1));
        previous.put(entity,tier);
        return tier;
    }

    static int tier(double squared, int old) {
        // Restore finer detail immediately on approach. Delay downshifts when
        // retreating so a camera hovering over a boundary doesn't flicker.
        if (squared <= 36 || (old == 0 && squared <= 42.25)) return 0;
        if (squared <= 144 || (old >= 0 && old <= 1 && squared <= 169)) return 1;
        if (squared <= 576 || (old >= 0 && old <= 2 && squared <= 676)) return 2;
        return 3;
    }

    public static Map<String,float[]> mesh(Map<String,float[]> model, int tier) {
        if (tier == 0 || model == null || model.isEmpty() || model.size() > 32) return model;
        if (cache == null || cache.original != model) {
            if (cache != null) cache.worker.interrupt();
            cache = new Build(model);
            cache.worker.start();
        }
        var levels = cache.ready;
        return levels == null ? model : levels.get(tier-1);
    }

    public static void clear() {
        previous.clear();
        if (cache != null) cache.worker.interrupt();
        cache = null;
    }

    private static final class Build implements Runnable {
        final Map<String,float[]> original;
        final Thread worker;
        volatile List<Map<String,float[]>> ready;
        Build(Map<String,float[]> original) {
            this.original = original;
            worker = new Thread(this,"Verity distant meshes");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
        }
        @Override public void run() {
            try {
                long total = 0;
                for (float[] bone : original.values()) total += bone.length;
                if (total > 32L * 24000) return;
                List<Map<String,float[]>> levels = List.of(new HashMap<>(),new HashMap<>(),new HashMap<>());
                for (var entry : original.entrySet()) {
                    if (worker.isInterrupted()) return;
                    float[][] variants = DemonMesh.levels(entry.getValue());
                    if (variants == null) return;
                    for (int i = 0; i < 3; i++) levels.get(i).put(entry.getKey(),variants[i]);
                }
                if (!worker.isInterrupted()) ready = levels;
            } catch (RuntimeException unsupported) {
                // No partial skeleton is published. Stay on the original until reload.
            }
        }
    }
}
