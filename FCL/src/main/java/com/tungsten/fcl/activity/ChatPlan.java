package com.tungsten.fcl.activity;

import com.google.gson.Gson;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.function.LongSupplier;

final class ChatPlan {
    static final int FREE = 20, PREVIEW = 200;
    static final long DAY = 86400000L;
    private static final Gson JSON = new Gson();
    private static final Object LOCK = new Object();
    private final Path path;
    private final LongSupplier clock;
    private final boolean demo;

    static final class State {
        long day;
        int used;
        long trialEnd;
        transient boolean preview;
        int limit() { return preview ? PREVIEW : FREE; }
        int remaining() { return Math.max(0, limit() - used); }
    }
    ChatPlan(File dir, boolean demo, LongSupplier clock) {
        this.path = new File(dir,"dialog-usage.json").toPath();
        this.clock = clock;
        this.demo = demo;
    }
    private State read(long now) throws IOException {
        State s = Files.exists(path) ? JSON.fromJson(new String(Files.readAllBytes(path), StandardCharsets.UTF_8), State.class) : new State();
        if (s == null || s.used < 0) throw new IOException("Unreadable usage");
        long today = Math.floorDiv(now+8*3600000L,DAY);
        if (s.day < today) { s.day=today; s.used=0; }
        s.preview = demo && now<s.trialEnd && now>=s.trialEnd-DAY;
        return s;
    }
    private void write(State s) throws IOException {
        Path tmp = Files.createTempFile(path.getParent(),"dialog",".tmp");
        try {
            Files.write(tmp,JSON.toJson(s).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(tmp); }
    }
    State status() throws IOException {
        synchronized (LOCK) { return read(clock.getAsLong()); }
    }
    State startPreview() throws IOException {
        synchronized (LOCK) {
            long now = clock.getAsLong();
            State s=read(now);
            if (demo && s.trialEnd==0) {
                s.trialEnd=now+DAY;
                s.preview=true;
                write(s);
            }
            return s;
        }
    }
    boolean use() throws IOException {
        synchronized (LOCK) {
            State s=read(clock.getAsLong());
            if (s.remaining()==0) return false;
            s.used++;
            write(s);
            return true;
        }
    }
}
