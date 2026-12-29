package com.tungsten.fcl.activity;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.UUID;
import java.util.function.Consumer;

/** One foreground client. This socket only exports the HUD, never accepts game commands. */
final class HudServer implements AutoCloseable, Runnable {
    private static final Object ENDPOINT_LOCK = new Object();
    private final Path file;
    private final Consumer<Boolean> connected;
    private final String key = UUID.randomUUID().toString();
    private volatile ServerSocket listener;
    private volatile Socket peer;
    private volatile boolean closed;
    private String[] frame = {"", "", "", "", ""};

    HudServer(Path file, Consumer<Boolean> connected) {
        this.file = file;
        this.connected = connected;
    }

    synchronized void publish(String room, String state, String code, String voice, String subtitle) {
        frame = new String[]{room, state, code, voice, subtitle};
        notifyAll();
    }

    @Override public void run() {
        Path tmp = null;
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            listener = server;
            if (closed) return;
            tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "hud-", ".tmp");
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(tmp))) {
                out.writeInt(server.getLocalPort());
                out.writeUTF(key);
            }
            synchronized (ENDPOINT_LOCK) {
                if (closed) return;
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            while (!closed) {
                try (Socket socket = server.accept()) {
                    peer = socket;
                    if (closed) break;
                    socket.setSoTimeout(1500);
                    socket.setTcpNoDelay(true);
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    if (!key.equals(input.readUTF())) continue;
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                    String[] sent = null;
                    while (!closed) {
                        String[] next;
                        synchronized (this) {
                            if (!closed && frame == sent) wait(3000);
                            next = frame;
                        }
                        if (closed) break;
                        out.writeBoolean(next != sent);
                        if (next != sent) for (String value : next) out.writeUTF(value);
                        out.flush();
                        if (input.read() != 1) break;
                        if (sent == null) connected.accept(true);
                        sent = next;
                    }
                } catch (IOException ignored) {
                    if (server.isClosed()) break;
                } finally {
                    peer = null;
                    connected.accept(false);
                }
            }
        } catch (IOException ignored) {
            // Android controls remain available if the bridge cannot start.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (tmp != null) try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            // A recreated Activity can already have published its own listener at the same path.
            synchronized (ENDPOINT_LOCK) {
                try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
                    in.readInt();
                    if (key.equals(in.readUTF())) Files.deleteIfExists(file);
                } catch (IOException ignored) {}
            }
        }
    }

    @Override public synchronized void close() {
        closed = true;
        notifyAll();
        ServerSocket server = listener;
        Socket client = peer;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        try { if (client != null) client.close(); } catch (IOException ignored) {}
    }
}
