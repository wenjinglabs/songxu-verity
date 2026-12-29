package cn.songxu.verity;

import java.util.Locale;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;
import varmite.verity.VerityConfig;
import varmite.verity.entity.VerityState;
import varmite.verity.entity.llm.AiManager;
import varmite.verity.event.ModEvents;

/** Compatibility for the phone's local chat session in private, integrated worlds. */
@Mod("songxudialog")
public final class JoinChat {
    public JoinChat() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    private static boolean enabled() {
        return ServerLifecycleHooks.getCurrentServer() instanceof IntegratedServer server
                && !server.m_6992_() // not published to LAN
                && "sx-local".equals(VerityConfig.AI_MODEL.get())
                && VerityConfig.AI_ENDPOINT.get().startsWith("http://127.0.0.1:")
                && VerityConfig.API_KEY.get().startsWith("sxlocal_");
    }

    private boolean firstChat;
    private int ticks;

    @SubscribeEvent
    public void stopped(ServerStoppedEvent event) {
        firstChat = false;
        ticks = 0;
    }

    // Advance only the first opportunity. The original mod continues to decide
    // whether it is safe to talk, who is nearby, and when to talk again.
    @SubscribeEvent
    public void companion(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || firstChat || ++ticks < 20) return;
        ticks = 0;
        if (!enabled() || !VerityState.hasSpawned) return;
        var actor = VerityState.verityEntity;
        if (actor == null || actor.m_213877_() || !(actor.m_9236_() instanceof ServerLevel level)
                || level.m_45930_(actor,32.0) == null) return;
        firstChat = true;
        VerityState.idleChatTimer = Math.min(600,VerityState.idleChatTimer);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void chat(ServerChatEvent event) {
        if (!enabled()) return;
        // Once the companion is present, the original handler runs on its own.
        if (VerityState.hasSpawned && VerityState.verityEntity != null
                && !VerityState.verityEntity.m_213877_()) return;
        if (ModEvents.hasVerityInInventory(event.getPlayer())) return;
        String text = event.getRawText().trim();
        if (text.isEmpty()) return;
        if (VerityConfig.REQUIRE_VERITY.get() && !text.toLowerCase(Locale.ROOT)
                .contains(VerityConfig.VERITY_CUSTOM_NAME.get().toLowerCase(Locale.ROOT))) return;
        AiManager.queryAI(null,"<"+event.getUsername()+"> "+text,event.getPlayer());
    }

    @SubscribeEvent
    public void welcome(ClientChatReceivedEvent event) {
        if (!event.isSystem() || !enabled()) return;
        switch (event.getMessage().getString()) {
            case "Need help setting up this mod? Watch this tutorial." ->
                event.setMessage(Component.m_237113_("可以直接和 Verity 聊天了。"));
            case "Setup Tutorial" ->
                event.setMessage(Component.m_237113_("点「聊天」，用「键盘」输入，点「确认」发送。"));
        }
    }
}
