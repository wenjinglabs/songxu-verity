package cn.songxu.verity.voice.mixin;

import cn.songxu.verity.WorldVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import varmite.verity.network.PlayTtsPayload;

/** Fixed story events bypass the chat endpoint. Do not replay local chat responses. */
@Mixin(targets = "varmite.verity.network.PlayTtsClientHandler", remap = false)
abstract class StoryVoice {
    @Inject(method = "handlePacket(Lvarmite/verity/network/PlayTtsPayload;)V",
            at = @At(value = "INVOKE", target = "Lvarmite/verity/client/audio/TTSHandler;playTTS(Ljava/lang/String;Lnet/minecraft/world/entity/player/Player;Lvarmite/verity/entity/verity/VerityEntity;)V"),
            require = 0)
    private static void songxu$voice(PlayTtsPayload packet, CallbackInfo ci) {
        WorldVoice.story(packet.text());
    }
}
