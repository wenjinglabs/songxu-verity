package cn.songxu.verity.display;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** One GPU texture, one decoder and at most one pending decoded picture. */
public final class IntroFrames {
    private static final String PREFIX = "textures/intro/frame_";
    private static final ResourceLocation SLOT = new ResourceLocation("songxudisplay", "intro");
    private static final boolean COMPACT = Boolean.getBoolean("songxu.compactEffects");
    private static IntroFrames active;
    private static boolean fallback = Boolean.getBoolean("songxu.disableIntroStream");
    private final ResourceManager resources = Minecraft.m_91087_().m_91098_();
    private final TextureManager manager = Minecraft.m_91087_().m_91097_();
    private final ExecutorService decoder = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Verity intro decoder");
        thread.setDaemon(true);
        return thread;
    });
    private DynamicTexture gpu;
    private int shown;
    private NativeImage ready;
    private int pending;
    private boolean busy, failed, closed;

    private IntroFrames() {}

    public static ResourceLocation texture(ResourceLocation original) {
        if (fallback) return original;
        try {
            String path = original.m_135815_();
            if (!path.startsWith(PREFIX) || !path.endsWith(".png")) return original;
            int frame = Integer.parseInt(path.substring(PREFIX.length(), path.length()-4));
            if (frame < 1 || frame > 248) return original;
            if (active == null) active = new IntroFrames();
            if (active.advance(frame, original)) return SLOT;
        } catch (IOException | RuntimeException | LinkageError unsupported) {
            // A different resource pack or missing native scaler can use the original blit.
        }
        fallback = true;
        close();
        return original;
    }

    private NativeImage read(ResourceLocation path) throws IOException {
        NativeImage src;
        try (InputStream stream = resources.m_215595_(path)) {
            src = NativeImage.m_85058_(stream);
        }
        if (!COMPACT) return src;
        try (src) {
            NativeImage small = new NativeImage(960,540,false);
            try {
                src.m_85034_(0,0,src.m_84982_(),src.m_85084_(),small);
                return small;
            } catch (Throwable t) {
                small.close();
                throw t;
            }
        }
    }

    // Only the render thread may touch the texture manager or the graphics driver.
    private boolean advance(int frame, ResourceLocation path) throws IOException {
        if (gpu == null) {
            try (NativeImage first = read(path)) {
                gpu = new DynamicTexture(first.m_84982_(),first.m_85084_(),false);
                manager.m_118495_(SLOT,gpu);
                upload(first);
                shown = frame;
            }
        }
        NativeImage next = null;
        int index = 0;
        synchronized (this) {
            if (failed) return false;
            if (ready != null && pending <= frame) {
                next = ready;
                index = pending;
                ready = null;
            }
            if (!busy && ready == null && shown < 248 && index < 248) {
                // Never enqueue a backlog. If decoding fell behind, jump to the clock.
                int target = Math.max(frame, Math.max(index, shown) + 1);
                busy = true;
                decoder.execute(() -> prepare(target));
            }
        }
        if (next != null) {
            try { upload(next); shown = index; }
            finally { next.close(); }
        }
        return true;
    }

    private void upload(NativeImage frame) throws IOException {
        NativeImage pixels = gpu.m_117991_();
        if (pixels == null || pixels.m_84982_()!=frame.m_84982_() || pixels.m_85084_()!=frame.m_85084_())
            throw new IOException("Intro dimensions changed");
        pixels.m_85054_(frame);
        gpu.m_117985_();
    }

    private void prepare(int frame) {
        NativeImage image = null;
        try {
            image = read(new ResourceLocation("verity",String.format(Locale.ROOT,PREFIX+"%04d.png",frame)));
        } catch (IOException | RuntimeException | LinkageError unsupported) {
            // Resume the original renderer on the next frame.
        } finally {
            synchronized (this) {
                busy = false;
                if (closed) {
                    if (image != null) image.close();
                } else {
                    pending = frame;
                    ready = image;
                    failed = image == null;
                }
            }
        }
    }

    public static void close() {
        IntroFrames instance = active;
        active = null;
        if (instance != null) instance.release();
    }

    private void release() {
        synchronized (this) {
            closed = true;
            if (ready != null) { ready.close(); ready = null; }
        }
        decoder.shutdownNow();
        if (gpu != null) {
            try { manager.m_118513_(SLOT); }
            finally { gpu.close(); gpu = null; }
        }
    }
}
