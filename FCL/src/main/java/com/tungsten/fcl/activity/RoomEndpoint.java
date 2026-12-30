package com.tungsten.fcl.activity;

/** The native guest API advertises its local Minecraft proxy. Never take an IP from an invite. */
final class RoomEndpoint {
    static int port(String url) {
        if ("127.0.0.1".equals(url)) return 25565;
        final String prefix = "127.0.0.1:";
        if (url == null || !url.startsWith(prefix) || url.length() > prefix.length() + 5) return 0;
        String digits = url.substring(prefix.length());
        try {
            int port = Integer.parseInt(digits);
            return port > 0 && port <= 65535 && Integer.toString(port).equals(digits) ? port : 0;
        } catch (NumberFormatException badPort) { return 0; }
    }
}
