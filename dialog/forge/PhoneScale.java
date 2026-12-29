package cn.songxu.verity.display.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Forge 47.3.19 / Minecraft 1.20.1 SRG names. Keep the vanilla minimum logical canvas. */
@Mixin(targets = "com.mojang.blaze3d.platform.Window", remap = false)
abstract class PhoneScale {
    @Shadow private int f_85361_; // framebufferWidth
    @Shadow private int f_85362_; // framebufferHeight

    @ModifyVariable(method = "m_85378_(D)V", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private double songxu$phoneGui(double vanilla) {
        if (!Boolean.getBoolean("songxu.largeGui")) return vanilla;
        // Use the space between integer GUI steps even when adaptive resolution changes.
        double fit = Math.min(f_85361_ / 320.0, f_85362_ / 240.0);
        return Math.max(1.0, fit);
    }
}
