package cn.songxu.verity.display.mixin;

import cn.songxu.verity.display.SphereCache;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "varmite.verity.entity.utils.SphereMesh", remap = false)
abstract class SphereDraw {
    @Inject(method = "drawSphere(Lorg/joml/Matrix4f;Lorg/joml/Matrix3f;Lcom/mojang/blaze3d/vertex/VertexConsumer;FIIIIIII)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void songxu$sphere(Matrix4f pose, Matrix3f normal, VertexConsumer vertices,
                                     float radius, int rows, int columns, int light,
                                     int r, int g, int b, int alpha, CallbackInfo ci) {
        if (SphereCache.draw(pose, normal, vertices, radius, rows, columns, light, r,g,b,alpha))
            ci.cancel();
    }
}
