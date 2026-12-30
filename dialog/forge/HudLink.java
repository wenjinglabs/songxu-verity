package cn.songxu.verity.display;

import java.io.*;
import java.net.*;
import java.nio.file.*;

/** Read-only local companion feed. No disk or socket I/O on Minecraft's render thread. */
final class HudLink {
    record Frame(String provider, String phase, String payload, String voice, String caption) {
        boolean host() { return phase.equals("host") || phase.equals("publish") || phase.equals("ready"); }
        String code() { return phase.equals("ready") ? payload : ""; }
        boolean ready() { return !code().isBlank(); }
        int joinPort() {
            if (!phase.equals("join") || payload.length() > 5) return 0;
            try {
                int port = Integer.parseInt(payload);
                return port > 0 && port <= 65535 && Integer.toString(port).equals(payload) ? port : 0;
            } catch (NumberFormatException badPort) { return 0; }
        }
    }
    static final Frame EMPTY = new Frame("", "", "", "", "");
    volatile Frame current = EMPTY;
    private final Path endpoint;

    HudLink(Path endpoint) { this.endpoint = endpoint; }

    void start() {
        Thread reader = new Thread(this::read, "Songxu HUD");
        reader.setDaemon(true);
        reader.start();
    }

    private void read() {
        int failures = 0;
        while (++failures <= 10) {
            try (Socket socket = new Socket()) {
                int port;
                String token;
                try (DataInputStream file = new DataInputStream(Files.newInputStream(endpoint))) {
                    port = file.readInt();
                    token = file.readUTF();
                }
                if (port < 1 || port > 65535 || token.length() != 36) return;
                socket.connect(new InetSocketAddress("127.0.0.1", port), 1200);
                socket.setSoTimeout(8000);
                socket.setTcpNoDelay(true);
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                out.writeUTF(token);
                while (true) {
                    if (in.readBoolean()) {
                        current = new Frame(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF());
                    }
                    out.write(1);
                    failures = 0;
                }
            } catch (IOException ignored) {
                current = EMPTY;
                try { Thread.sleep(800); } catch (InterruptedException done) { return; }
            }
        }
    }
}
