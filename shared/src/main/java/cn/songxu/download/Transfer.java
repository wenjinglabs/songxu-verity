package cn.songxu.download;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;

/** One foreground preparation session per app process. The updater runs independently. */
public final class Transfer {
    private static volatile Transfer current = new Transfer("");
    public static Transfer current() { return current; }
    public static Transfer begin(String title) {
        Transfer previous=current;
        previous.finish();
        return current=new Transfer(title);
    }
    public static final class Stopped extends CancellationException {}
    private Transfer(String title) { this.title=title; active=!title.isEmpty(); }

    public final String title;
    public volatile boolean active, paused, offline, stopped, checking;
    public volatile long done, total, retryAt, lastRead;
    public volatile int files, fileCount;
    public final AtomicLong network=new AtomicLong();
    private final Map<String,Long> sizes=new HashMap<>();
    private final Set<String> complete=new HashSet<>();
    private int wakeups;

    public synchronized void finish() {
        active=false;
        paused=false;
        offline=false;
        notifyAll();
    }
    public synchronized void toggle() { paused=!paused; notifyAll(); }
    public synchronized void stop() { stopped=true; paused=false; notifyAll(); }
    public synchronized void retryNow() { retryAt=0; wakeups++; notifyAll(); }
    public synchronized void networkAvailable(boolean value) {
        if (offline==value) {
            offline=!value;
            if (value) retryNow();
            notifyAll();
        }
    }

    public void check() {
        if (!active) return;
        if (paused || offline) synchronized (this) {
            while (active && (paused || offline) && !stopped) waitFor(500);
        }
        if (stopped || Thread.currentThread().isInterrupted()) throw new Stopped();
    }

    private void waitFor(long ms) {
        try { wait(ms); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new Stopped(); }
    }

    public synchronized void retry(int attempt) {
        long until=now()+Math.min(30000,1000L << Math.min(5, Math.max(0,attempt-1)));
        int before=wakeups;
        if (active) retryAt=until;
        while (before==wakeups && !stopped && now()<until) waitFor(Math.max(1,until-now()));
        check();
    }
    public static long now() { return System.nanoTime()/1000000L; }
    public void received(long n) {
        if (!active || n<=0) return;
        network.addAndGet(n);
        lastRead=now();
    }

    public void bytes(long count, long length) {
        if (active && fileCount==0) {
            total=length;
            done=count;
        }
    }

    public synchronized void plan(Map<String,Long> index,Set<String> installed) {
        if (!active) return;
        sizes.clear();
        sizes.putAll(index);
        complete.clear();
        done=0;
        total=0;
        for (long size : index.values()) total+=size;
        fileCount=index.size();
        files=0;
        for (String hash:installed) file(hash);
    }

    public synchronized void file(String name) {
        if (!active) return;
        Long size=sizes.get(name);
        if (size!=null && complete.add(name)) {
            done+=size;
            files=complete.size();
        }
    }
}
