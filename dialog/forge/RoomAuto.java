package cn.songxu.verity.display;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;

/** One decision per game launch. Only the authenticated Android session can arm an action. */
final class RoomAuto {
    private boolean finished, enteredWorld, sawTitle;

    void tick(Minecraft mc, HudLink.Frame frame) {
        if (finished) return;
        var screen = mc.f_91080_;
        var server = mc.m_91092_();
        if (mc.f_91074_ != null && mc.f_91073_ != null) {
            enteredWorld = true;
            if (server == null || server.m_6992_() || frame.ready()) {
                finished = true;
                return;
            }
            if (screen != null || mc.m_91265_() != null || !frame.phase().equals("publish")) return;
            finished = true;
            boolean opened = false;
            try {
                if (mc.m_91400_()) {
                    int port = HttpUtil.m_13939_();
                    if (port > 0 && port <= 65535)
                        opened = server.m_7386_(server.m_130008_(), false, port);
                }
            } catch (RuntimeException ignored) {
                // Keep manual LAN controls usable on a bind failure.
            }
            String text = opened ? "已对局域网开放，正在创建房间…" : "未能自动开放，请在菜单中手动开放";
            mc.f_91065_.m_93063_(Component.m_237113_(text), false);
            return;
        }
        if (enteredWorld && server == null) {
            finished = true;
            return;
        }
        if (!(screen instanceof TitleScreen title)) {
            // Never pull the player back into a connection after choosing a different screen.
            if (sawTitle && (frame.phase().equals("guest") || frame.phase().equals("join"))) finished = true;
            return;
        }
        if (mc.m_91265_() != null || server != null || mc.f_91073_ != null || mc.m_91403_() != null) return;
        sawTitle = true;
        int port = frame.joinPort();
        if (port == 0) return;
        finished = true; // consume before connecting, including failure and cancellation
        if (!mc.m_91400_()) return;
        ServerData data = new ServerData(frame.provider(), "127.0.0.1:" + port, true);
        ConnectScreen.m_278792_(title, mc, new ServerAddress("127.0.0.1", port), data, false);
    }

    void leave() {
        if (enteredWorld) finished = true;
    }
}
