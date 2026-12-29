package cn.songxu.verity;

import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import varmite.verity.VerityConfig;

/** Relay world presence and allowlisted cue IDs only. No audio or arbitrary chat text. */
@Mod.EventBusSubscriber(modid="songxudialog")
public final class WorldVoice {
    private static final Executor events = Executors.newSingleThreadExecutor(work -> {
        Thread t = new Thread(work, "World presence");
        t.setDaemon(true);
        return t;
    });

    @SubscribeEvent public static void enter(ClientPlayerNetworkEvent.LoggingIn event) { report("enter"); }
    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) { report("leave"); }

    public static void story(String text) {
        if (text == null) return;
        String cue = switch (text) {
            case "IT BURNS" -> "burn";
            case "GET ME OUT OF HERE" -> "escape";
            case "HELP ME IT BURNS" -> "help";
            case "AGH IT BURNS" -> "fire";
            case "AGH" -> "cry";
            case "Ayo chat why u lettin me despawn like that" -> "gone";
            case "AAAAAAAAHHH" -> "scream";
            case "The darkness... it's gone. Thank you." -> "dark";
            case "I'm alone... where did you go?" -> "alone";
            case "Ouch" -> "hurt";
            case "DO NOT DO THAT!" -> "stop";
            case "Ayo chat why u let me explode" -> "boom";
            case "You can't trap me lil bro." -> "trap";
            default -> null;
        };
        if (cue != null && !VerityConfig.USE_TTS.get()) report("cue/" + cue);
    }

    private static void report(String action) {
        try {
            String root = VerityConfig.AI_ENDPOINT.get();
            String key = VerityConfig.API_KEY.get();
            if (!root.matches("http://127[.]0[.]0[.]1:[0-9]{1,5}/v1/") ||
                    !key.matches("sxlocal_[0-9a-f]{32}") || !"sx-local".equals(VerityConfig.AI_MODEL.get())) return;
            events.execute(() -> {
                for (int i=0; i<(action.startsWith("cue/") ? 1 : 2); ++i) {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection)new URL(root+"world/"+action).openConnection(Proxy.NO_PROXY);
                        conn.setInstanceFollowRedirects(false);
                        conn.setConnectTimeout(750);
                        conn.setReadTimeout(750);
                        conn.setRequestMethod("POST");
                        conn.setRequestProperty("Authorization","Bearer "+key);
                        conn.setDoOutput(true);
                        conn.setFixedLengthStreamingMode(0);
                        conn.getOutputStream().close();
                        if (conn.getResponseCode()==200) return;
                    } catch (Exception ignored) {
                        // Hands-free mode remains unavailable without a local session.
                    } finally {
                        if (conn!=null) conn.disconnect();
                    }
                }
            });
        } catch (RuntimeException ignored) { /* Config may already be closed on logout. */ }
    }
}
