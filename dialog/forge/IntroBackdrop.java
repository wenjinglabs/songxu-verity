package cn.songxu.verity.display;

import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Clear only the Verity opening screen, before it draws its aspect-fitted frames. */
@Mod("songxudisplay")
public final class IntroBackdrop {
    public IntroBackdrop() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void leaveWorld(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        DemonDetail.clear();
    }

    @SubscribeEvent
    public void afterIntro(ScreenEvent.Closing event) {
        if (event.getScreen().getClass().getName().equals("varmite.verity.client.IntroVideoScreen"))
            IntroFrames.close();
    }

    @SubscribeEvent
    public void beforeIntro(ScreenEvent.Render.Pre event) {
        var screen = event.getScreen();
        if (!screen.getClass().getName().equals("varmite.verity.client.IntroVideoScreen")) return;
        // GuiGraphics.fill(0, 0, screen.width, screen.height, opaque black), 1.20.1 SRG.
        event.getGuiGraphics().m_280509_(0, 0, screen.f_96543_, screen.f_96544_, 0xff000000);
    }
}
