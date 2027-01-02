package cn.songxu.verity.display.mixin;

import java.util.function.BiFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only Verity 6.0.0's settings UI. Leave Forge, YACL and renderer callbacks intact. */
@Mixin(targets="varmite.verity.VerityConfigUI", remap=false)
abstract class ManagedConfig {
    @Redirect(method="onClientSetup", at=@At(value="INVOKE",
        target="Lnet/minecraftforge/common/MinecraftForge;registerConfigScreen(Ljava/util/function/BiFunction;)V"), require=1)
    private static void songxu$managed(BiFunction<Minecraft, Screen, Screen> factory) {
        // No editable config entry in the Mods menu.
    }

    @Inject(method="createYACLScreen(Lnet/minecraft/client/gui/screens/Screen;Z)Lnet/minecraft/client/gui/screens/Screen;",
            at=@At("HEAD"), cancellable=true, require=1)
    private static void songxu$back(Screen parent, boolean refresh, CallbackInfoReturnable<Screen> ci) {
        ci.setReturnValue(parent);
    }
}
