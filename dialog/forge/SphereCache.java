package cn.songxu.verity.display;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** Reuse only the local-space geometry. Pose, lighting, expression and tint stay live. */
public final class SphereCache {
    private static final int GRID = 16;
    private static final int SIDE = GRID + 2;
    private static final int STRIDE = 8;
    private static final boolean DISABLED = Boolean.getBoolean("songxu.disableSphereCache");
    private static final float[] FACE = bake(.5f);
    private static final float[] TEETH = bake(.5f * 1.002f);
    private SphereCache() {}

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static float[] bake(float radius) {
        // Verity draws the last latitude and longitude inclusively, including the seam.
        float[] out = new float[SIDE * SIDE * STRIDE];
        for (int row = 0; row < SIDE; row++) {
            float a = (float)(row * Math.PI / GRID);
            double ring = radius * Math.sin(a);
            float y = (float)(radius * Math.cos(a));
            float v = .25f + (float)(a / Math.PI) * .5f;
            for (int col = 0; col < SIDE; col++) {
                float b = (float)(col * 2 * Math.PI / GRID);
                float x = (float)(ring * Math.cos(b));
                float z = (float)(ring * Math.sin(b));
                float length = (float)Math.sqrt(x*x + y*y + z*z);
                int i = (row * SIDE + col) * STRIDE;
                out[i] = x;
                out[i+1] = y;
                out[i+2] = z;
                out[i+3] = clamp(.5f + ((float)(b / (2 * Math.PI)) - .5f) * 1.3f);
                out[i+4] = clamp(.5f + (v - .5f) * 1.4444444f);
                out[i+5] = x / length;
                out[i+6] = y / length;
                out[i+7] = z / length;
            }
        }
        return out;
    }

    public static boolean draw(Matrix4f pose, Matrix3f normal, VertexConsumer vertices,
                               float radius, int rows, int columns, int light,
                               int r, int g, int b, int alpha) {
        if (DISABLED || rows != GRID || columns != GRID) return false;
        float[] data = radius == .5f ? FACE : radius == .5f * 1.002f ? TEETH : null;
        if (data == null) return false;
        for (int row = 0; row <= GRID; row++) {
            for (int col = 0; col <= GRID; col++) {
                int corner = (row * SIDE + col) * STRIDE;
                for (int k = 0; k < 4; k++) {
                    int i = corner + ((k == 1 || k == 2 ? SIDE : 0) + (k >= 2 ? 1 : 0)) * STRIDE;
                    vertices.m_252986_(pose, data[i], data[i+1], data[i+2])
                            .m_6122_(r,g,b,alpha).m_7421_(data[i+3], data[i+4])
                            .m_86008_(OverlayTexture.f_118083_).m_85969_(light)
                            .m_252939_(normal, data[i+5], data[i+6], data[i+7]).m_5752_();
                }
            }
        }
        return true;
    }
}
