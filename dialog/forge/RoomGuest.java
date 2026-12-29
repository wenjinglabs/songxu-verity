package cn.songxu.verity.display.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;

@Mixin(targets="net.minecraft.client.server.LanServerDetection$LanServerList", remap=false)
abstract class RoomGuest {
    @Shadow public abstract void m_120096_(String entry, InetAddress address);
    @Inject(method="<init>()V",at=@At("RETURN"))
    private void songxu$room(CallbackInfo ci){
        String path=System.getProperty("songxu.room.guest");
        if(path==null) return;
        try {
            int port=Integer.parseInt(Files.readString(Path.of(path)));
            if(port>0 && port<=65535)
                m_120096_("[MOTD]嵩序房间[/MOTD][AD]"+port+"[/AD]",InetAddress.getByName("127.0.0.1"));
        } catch(Exception ignored){}
    }
}
