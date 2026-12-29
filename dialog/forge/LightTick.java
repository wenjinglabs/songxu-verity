package cn.songxu.verity.display.mixin;

import cn.songxu.verity.display.LightBudget;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import varmite.verity.client.DynamicLightManager.Beam;

@Mixin(targets = "varmite.verity.event.ModClientEvents", remap = false)
abstract class LightTick {
    @Shadow private static long lastChunkUpdateTime;

    // Verity has already interpolated every player's beam for this frame.
    // Leave its actual invalidation (including cleanup of old sections) intact.
    @Inject(method = "onRenderTick(Lnet/minecraftforge/event/TickEvent$RenderTickEvent;)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/System;currentTimeMillis()J"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0)
    private static void songxu$unchanged(TickEvent.RenderTickEvent event, CallbackInfo ci,
                                         Minecraft client, List<Beam> beams, float partial) {
        if (LightBudget.skip(client.f_91073_, beams, lastChunkUpdateTime)) ci.cancel();
    }
}
