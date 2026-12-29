package cn.songxu.verity.display.mixin;

import cn.songxu.verity.display.DemonDetail;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import varmite.verity.client.render.BedrockPolyMesh;
import varmite.verity.entity.demon.VerityDemonEntity;

@Mixin(targets = "varmite.verity.entity.demon.rendering.VerityDemonRenderer", remap = false)
abstract class DemonDraw {
    @Unique private int songxu$tier;

    @Inject(method = "render(Lvarmite/verity/entity/demon/VerityDemonEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), require = 0)
    private void songxu$begin(VerityDemonEntity demon, float yaw, float partial, PoseStack pose,
                              MultiBufferSource source, int light, CallbackInfo ci) {
        songxu$tier = DemonDetail.select(demon);
    }

    @Inject(method = "render(Lvarmite/verity/entity/demon/VerityDemonEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"), require = 0)
    private void songxu$end(CallbackInfo ci) {
        songxu$tier = 0;
    }

    // Keep GeckoLib's skeleton, animation, lighting and vertex pipeline unchanged.
    @Redirect(method = "renderCubesOfBone(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V",
            at = @At(value = "INVOKE",target = "Lvarmite/verity/client/render/BedrockPolyMesh;forModel(Lnet/minecraft/resources/ResourceLocation;)Ljava/util/Map;"),
            require = 0)
    private Map<String,float[]> songxu$mesh(ResourceLocation asset) {
        return DemonDetail.mesh(BedrockPolyMesh.forModel(asset),songxu$tier);
    }
}
