package com.tungsten.fcl.activity;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import cn.songxu.verity.display.HudProbe;

/** Local JVM smoke test of both production endpoints, without Android or Minecraft. */
public class HudBridgeTest {
    static void await(String stage, BooleanSupplier condition) throws InterruptedException {
        long until = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= until) throw new AssertionError(stage);
            Thread.sleep(15);
        }
    }

    public static void main(String[] args) throws Exception {
        if (RoomEndpoint.port("127.0.0.1")!=25565 || RoomEndpoint.port("127.0.0.1:49913")!=49913)
            throw new AssertionError("local endpoint");
        for (String url : new String[]{"", "127.0.0.1:0","127.0.0.1:65536","127.0.0.1:+9","127.0.0.1:-1",
                "127.0.0.1:12/path", "127.0.0.1.example:1234", "192.168.1.1:25565","localhost:80",null})
            if (RoomEndpoint.port(url)!=0) throw new AssertionError("non-local or malformed endpoint");
        Path path = Files.createTempDirectory("hud-test").resolve("endpoint");
        AtomicBoolean live = new AtomicBoolean();
        HudProbe probe = new HudProbe(path);
        try (HudServer server = new HudServer(path, live::set)) {
            server.publish("嵩序联机","host","","黄豆","字幕");
            new Thread(server).start();
            await("endpoint", () -> Files.exists(path));
            try (DataInputStream file = new DataInputStream(Files.newInputStream(path));
                 Socket bad = new Socket("127.0.0.1", file.readInt())) {
                bad.setSoTimeout(2500);
                new DataOutputStream(bad.getOutputStream()).writeUTF("wrong");
                if (bad.getInputStream().read() != -1 || live.get()) throw new AssertionError("unexpected access");
            }
            probe.start();
            await("open", () -> live.get() && probe.waiting());
            server.publish("嵩序联机","ready","2P-TEST-CODE","免提中","");
            await("code", () -> probe.ready("2P-TEST-CODE"));
            Thread.sleep(3300);
            if (!live.get() || !probe.ready("2P-TEST-CODE")) throw new AssertionError("heartbeat");
            server.publish("陶瓦联机","guest","","","");
            await("guest", probe::guest);
            server.publish("陶瓦联机","join","25565","","");
            await("local guest", () -> probe.joining(25565));
            server.publish("嵩序联机","join","65536","","");
            await("invalid port", () -> probe.joining(0));
            server.publish("嵩序联机","publish","","","");
            await("publish", probe::publish);
            server.publish("陶瓦联机","ready","test-terracotta","","");
            await("second code", () -> probe.ready("test-terracotta"));
        }
        await("clear", () -> !live.get() && probe.empty() && !Files.exists(path));
        try (HudServer replacement = new HudServer(path, live::set)) {
            replacement.publish("嵩序联机","host","","黄豆","字幕");
            new Thread(replacement).start();
            await("reconnect", () -> live.get() && probe.waiting());
        }
        await("cleanup", () -> !live.get() && probe.empty() && !Files.exists(path));
        Files.delete(path.getParent());
        System.out.println("PASS auth, caption, invitation, heartbeat, guest, disconnect, reconnect, cleanup");
    }
}
