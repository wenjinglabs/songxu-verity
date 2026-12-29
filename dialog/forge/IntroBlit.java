package cn.songxu.verity.display.mixin;

import cn.songxu.verity.display.IntroFrames;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "varmite.verity.client.IntroVideoScreen", remap = false)
abstract class IntroBlit {
    // Keep the original clock, sound, aspect ratio, skip action and screen transition.
    @Redirect(method = "m_88315_(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;m_280163_(Lnet/minecraft/resources/ResourceLocation;IIFFIIII)V"),
        require = 0)
    private void songxu$frame(GuiGraphics graphics, ResourceLocation frame, int x, int y,
                              float u, float v, int w, int h, int tw, int th) {
        ResourceLocation texture = IntroFrames.texture(frame);
        graphics.m_280163_(texture, x, y, u, v, w, h, tw, th);
    }
}
