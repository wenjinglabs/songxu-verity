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

/** Only world lifecycle signals cross the process boundary. No audio or transcript. */
@Mod.EventBusSubscriber(modid="songxudialog")
public final class WorldVoice {
    private static final Executor events = Executors.newSingleThreadExecutor(work -> {
        Thread t = new Thread(work, "World presence");
        t.setDaemon(true);
        return t;
    });

    @SubscribeEvent public static void enter(ClientPlayerNetworkEvent.LoggingIn event) { report("enter"); }
    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) { report("leave"); }

    private static void report(String action) {
        try {
            String root = VerityConfig.AI_ENDPOINT.get();
            String key = VerityConfig.API_KEY.get();
            if (!root.matches("http://127[.]0[.]0[.]1:[0-9]{1,5}/v1/") ||
                    !key.matches("sxlocal_[0-9a-f]{32}") || !"sx-local".equals(VerityConfig.AI_MODEL.get())) return;
            events.execute(() -> {
                for (int i=0; i<2; ++i) {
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
