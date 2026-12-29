package cn.songxu.verity.display.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.nio.file.Files;
import java.nio.file.Path;

/** Only the integrated server's own LAN announcement is trusted, never LAN broadcasts or chat. */
@Mixin(targets="net.minecraft.client.server.LanServerPinger", remap=false)
abstract class RoomHost {
    @Shadow @Final private String f_120106_;
    @Inject(method="run()V",at=@At("HEAD"))
    private void songxu$opened(CallbackInfo ci){
        String path=System.getProperty("songxu.room.host");
        if(path==null) return;
        try {
            int port=Integer.parseInt(f_120106_);
            if(port>0 && port<=65535) {
                Path target=Path.of(path);
                Path pending=Path.of(path+".new");
                Files.writeString(pending,f_120106_);
                Files.move(pending,target,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            }
        } catch(Exception ignored){}
    }
    @Inject(method={"interrupt()V","run()V"},at=@At("RETURN"))
    private void songxu$closed(CallbackInfo ci){
        String path=System.getProperty("songxu.room.host");
        if(path==null) return;
        try {
            Path p=Path.of(path);
            if(Files.readString(p).equals(f_120106_)) Files.deleteIfExists(p);
        } catch(Exception ignored){}
    }
}
