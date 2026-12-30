package cn.songxu.verity.display;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Client only. SRG names for 1.20.1, Forge 47.3.19. */
public final class Companion {
    private static final int GOLD = 0xffffd678, WHITE = 0xfff5f6fc, SOFT = 0xffc4cddd;
    private final RoomAuto auto = new RoomAuto();
    private final HudLink link;
    private String announced = "", lastText = "";
    private long noticeEnds;
    private int wrapWidth;
    private final List<String> lines = new ArrayList<>(3);

    Companion(Path endpoint) {
        link = new HudLink(endpoint);
        link.start();
    }

    @SubscribeEvent public void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) auto.tick(game(), link.current);
    }

    @SubscribeEvent public void leave(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        auto.leave();
    }

    // Leave all vanilla and modded actions in place, including LAN and player reporting.
    @SubscribeEvent public void pause(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen parent) || !link.current.host()) return;
        int bottom = 0;
        for (var item : event.getListenersList()) {
            if (item instanceof Button button && button.f_93624_) {
                bottom = Math.max(bottom, button.m_252907_() + button.m_93694_());
            }
        }
        if (bottom == 0) return; // pause with hidden controls
        int x = parent.f_96543_ / 2 - 100, y = bottom + 5, width = 200;
        if (y + 21 > parent.f_96544_) {
            width = Math.min(96, parent.f_96543_ / 2 - 12);
            x = parent.f_96543_ / 2 - width / 2;
            y = 6;
        }
        // The invite view rechecks the feed on every action, including expiry and disconnect.
        event.addListener(new Key(x, y, width, 20, "邀请好友", true,
                b -> game().m_91152_(new Invite(parent, link))));
    }

    private static Minecraft game() { return Minecraft.m_91087_(); }

    private static void center(GuiGraphics g, String text, int x, int y, int color) {
        Font font = game().f_91062_;
        g.m_280056_(font, text, x - font.m_92895_(text) / 2, y, color, false);
    }

    private static void headline(GuiGraphics g, String text, int x, int y, float scale, int color) {
        var pose = g.m_280168_();
        pose.m_85836_();
        try {
            pose.m_252880_(x, y, 0);
            pose.m_85841_(scale, scale, 1);
            center(g, text, 0, 0, color);
        } finally {
            pose.m_85849_();
        }
    }

    private static void plate(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.m_280509_(x + 2, y, x + w - 2, y + 1, color);
        g.m_280509_(x + 1, y + 1, x + w - 1, y + 2, color);
        g.m_280509_(x, y + 2, x + w, y + h - 2, color);
        g.m_280509_(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
        g.m_280509_(x + 2, y + h - 1, x + w - 2, y + h, color);
    }

    private static final class Key extends Button {
        private final boolean main;
        Key(int x, int y, int w, int h, String text, boolean main, OnPress action) {
            super(x, y, w, h, Component.m_237113_(text), action, f_252438_);
            this.main = main;
        }
        @Override protected void m_87963_(GuiGraphics g, int mx, int my, float t) {
            int x = m_252754_(), y = m_252907_(), w = m_5711_(), h = m_93694_();
            int paper = !f_93623_ ? 0xff303744 : main ?
                    (m_198029_() ? 0xffffe6ab : GOLD) : (m_198029_() ? 0xff465366 : 0xff343e4c);
            plate(g, x, y, w, h, paper);
            center(g, m_6035_().getString(), x+w/2, y+(h-8)/2, !f_93623_ ? SOFT : main ? 0xff261d0f : WHITE);
        }
    }

    private static final class Invite extends Screen {
        private final Screen parent;
        private final HudLink link;
        private Key action;
        private String copied = "", label = "";
        private long copiedUntil;

        Invite(Screen parent, HudLink link) {
            super(Component.m_237113_("邀请好友"));
            this.parent = parent;
            this.link = link;
        }
        @Override protected void m_7856_() {
            int x = f_96543_/2, y = f_96544_/2 + 36;
            label = "";
            m_142416_(new Key(x-113, y, 66, 24, "返回", false, b -> m_7379_()));
            action = m_142416_(new Key(x-41, y, 154, 24, "", true, b -> act()));
        }
        private boolean canShare(HudLink.Frame frame) {
            var server = game().m_91092_();
            return frame.host() && !frame.ready() && server != null && !server.m_6992_();
        }
        private void act() {
            HudLink.Frame frame = link.current;
            if (frame.ready()) {
                game().f_91068_.m_90911_(frame.code());
                copied = frame.code();
                copiedUntil = System.nanoTime() + 2_000_000_000L;
            } else if (canShare(frame)) {
                game().m_91152_(new ShareToLanScreen(this));
            }
        }
        @Override public void m_7379_() { game().m_91152_(parent); }
        @Override public void m_88315_(GuiGraphics g, int mouseX, int mouseY, float t) {
            m_280273_(g);
            HudLink.Frame frame = link.current;
            int x = f_96543_/2, y = f_96544_/2;
            boolean share = canShare(frame);
            String codeName = frame.provider().equals("陶瓦联机") ? "邀请码" : "联机码";
            String text = frame.ready() ? (copied.equals(frame.code()) && System.nanoTime()<copiedUntil ?
                    "已复制" : "复制"+codeName) : share ? "对局域网开放" : frame.host() ? "正在获取"+codeName : "未连接";
            action.f_93623_ = frame.ready() || share;
            if (!text.equals(label)) action.m_93666_(Component.m_237113_(label = text));
            plate(g, x-128, y-74, 256, 148, 0xfa171c24);
            headline(g, "邀请好友", x, y-61, 1.25f, WHITE);
            plate(g, x-113, y-39, 226, 49, 0xff29323e);
            center(g, frame.provider() + (frame.ready() ? " · "+codeName : ""), x, y-29, SOFT);
            String info = frame.ready() ? frame.code() : share ? "世界尚未开放" :
                    frame.host() ? "正在创建房间…" : "联机已断开";
            Font font = game().f_91062_;
            if (font.m_92895_(info) > 210) info = font.m_92834_(info, 196) + "…";
            float scale = Math.min(frame.ready() ? 2f : 1.25f, 210f / Math.max(1, font.m_92895_(info)));
            headline(g, info, x, y-6-Math.round(4*scale), scale, GOLD);
            center(g, frame.ready() ? (frame.code().startsWith("2P-") ? "双人房 · 发送时请保留 2P 前缀" : "只发给信任的朋友，双方选择同一线路") :
                    share ? "确认开放后，回到这里查看"+codeName :
                    frame.host() ? "请稍候，开好后会在游戏里提醒你" : "请从侧栏的联机菜单重试", x, y+19, SOFT);
            super.m_88315_(g, mouseX, mouseY, t);
        }
    }

    @SubscribeEvent public void hud(RenderGuiEvent.Post event) {
        Minecraft mc = game();
        if (mc.f_91074_ == null || mc.f_91080_ != null || mc.f_91066_.f_92062_) return;
        HudLink.Frame frame = link.current;
        if (!frame.ready()) {
            announced = "";
            noticeEnds = 0;
        } else if (!frame.code().equals(announced)) {
            announced = frame.code();
            noticeEnds = System.nanoTime() + 6_000_000_000L;
        }
        boolean notice = noticeEnds != 0 && System.nanoTime() < noticeEnds;
        if (frame.voice().isEmpty() && frame.caption().isEmpty() && !notice) return;
        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.f_91062_;
        int mid = g.m_280182_()/2, top = g.m_280206_()/6;
        // Leave the crosshair clear even with a notice and three lines at the minimum GUI height.
        if (notice && !frame.caption().isEmpty()) top = Math.min(top, g.m_280206_()/2 - 90);
        if (notice) {
            String hint = "房间已开好  ·  菜单 → 邀请好友";
            int half = font.m_92895_(hint)/2 + 10;
            plate(g, mid-half, top, 2*half, 18, 0xe61b202a);
            center(g, hint, mid, top+5, GOLD);
            top += 21;
        }
        if (frame.voice().isEmpty() && frame.caption().isEmpty()) return;
        int max = Math.min(302, g.m_280182_()*3/5);
        if (!lastText.equals(frame.caption()) || wrapWidth != max) {
            wrapWidth = max;
            lastText = frame.caption();
            String rest = lastText.replace('\n', ' ').strip();
            lines.clear();
            while (!rest.isEmpty() && lines.size() < 3) {
                String line = font.m_92834_(rest, max);
                if (line.isEmpty()) break;
                if (lines.size() == 2 && rest.length() > line.length()) line = font.m_92834_(line, max-12) + "…";
                lines.add(line);
                rest = rest.substring(Math.min(line.length(), rest.length())).stripLeading();
            }
        }
        String speaker = lines.isEmpty() ? frame.voice() : "黄豆";
        int w = font.m_92895_(speaker) + 26;
        for (String line : lines) w = Math.max(w, font.m_92895_(line)+22);
        int left = mid-w/2;
        plate(g, left, top, w, 19 + lines.size()*12, 0xe6191f29);
        int accent = lines.isEmpty() ? 0xff95ebce : GOLD;
        g.m_280509_(left+7, top+7, left+10, top+11, accent);
        g.m_280056_(font, speaker, left+14, top+5, accent, false);
        for (int i=0; i<lines.size(); ++i)
            g.m_280056_(font, lines.get(i), left+10, top+17+i*12, WHITE, false);
    }
}
