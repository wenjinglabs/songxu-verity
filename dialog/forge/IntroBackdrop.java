package cn.songxu.verity.display;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Clear only the Verity opening screen, before it draws its aspect-fitted frames. */
@Mod("songxudisplay")
public final class IntroBackdrop {
    public IntroBackdrop() {
        MinecraftForge.EVENT_BUS.register(this);
        String endpoint = System.getProperty("songxu.hud");
        if (endpoint != null) MinecraftForge.EVENT_BUS.register(new Companion(java.nio.file.Path.of(endpoint)));
    }

    // FCL sends the otherwise unbound F13 on the two threshold crossings.
    // Holding Ctrl instead would turn drop-item into drop-stack while running.
    private final boolean stickSprint = Boolean.getBoolean("songxu.stickSprint");
    private boolean sprintHeld;

    @SubscribeEvent
    public void onStick(InputEvent.Key event) {
        if (!stickSprint || event.getKey() != 302) return;
        if (event.getAction() == 0) {
            releaseSprint();
        } else if (event.getAction() == 1 && !sprintHeld) {
            Minecraft mc = Minecraft.m_91087_();
            if (mc.f_91074_ == null || mc.f_91080_ != null) return;
            // Only press the normal sprint binding. Vanilla decides if the player can sprint.
            var sprint = mc.f_91066_.f_92091_;
            if (sprint.m_90857_()) return;
            sprint.m_7249_(true);
            sprintHeld = true;
        }
    }

    private void releaseSprint() {
        if (!sprintHeld) return;
        sprintHeld = false;
        Minecraft mc = Minecraft.m_91087_();
        var sprint = mc.f_91066_.f_92091_;
        if (sprint.m_90857_()) {
            sprint.m_7249_(false);
            // With vanilla toggle-sprint enabled a release is ignored. Toggle back once.
            if (sprint.m_90857_()) sprint.m_7249_(true);
        }
        // Merely releasing the key does not stop an already sprinting player holding W.
        if (mc.f_91074_ != null) mc.f_91074_.m_6858_(false);
    }

    @SubscribeEvent
    public void openScreen(ScreenEvent.Opening event) {
        releaseSprint();
    }

    @SubscribeEvent
    public void leaveWorld(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        releaseSprint();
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
