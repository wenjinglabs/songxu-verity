package com.tungsten.fcl.activity;

import cn.songxu.download.Transfer;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class ResourcePool {
    public record Item(String name, long bytes, String url, String hash) {}
    private final File root;
    private final Consumer<String> progress;
    private final Map<String,Long> counts = new HashMap<>();
    private final long total;
    private final Transfer task=Transfer.current();
    private int previous = -1;
    private ResourcePool(File root, Item[] items, Consumer<String> progress) {
        this.root=root;
        this.progress=progress;
        total=Arrays.stream(items).mapToLong(Item::bytes).sum();
    }
    private synchronized void update(Item item, long bytes) {
        counts.put(item.name, bytes);
        long done=counts.values().stream().mapToLong(Long::longValue).sum();
        if (!item.name.endsWith(".apk") && !item.name.endsWith(".vdp")) task.bytes(done,total);
        int percent=(int)(done*100/total);
        if(percent!=previous) {
            previous=percent;
            progress.accept(percent+"%  ·  "+done/1000000+" / "+total/1000000+" MB");
        }
    }
    static boolean valid(File file, Item item) throws Exception {
        return valid(file,item,null);
    }
    static boolean valid(File file, Item item, Transfer job) throws Exception {
        if(!file.isFile() || file.length()!=item.bytes) {
            if(job!=null) job.advance(item.bytes);
            return false;
        }
        MessageDigest digest=MessageDigest.getInstance(item.hash().length()==64 ? "SHA-256" : "SHA-512");
        try(InputStream in=new FileInputStream(file)) {
            byte[] buf=new byte[131072];
            for(int n;(n=in.read(buf))!=-1;) { digest.update(buf,0,n); if(job!=null) job.advance(n); }
        }
        StringBuilder hex=new StringBuilder();
        for(byte b:digest.digest()) hex.append(Integer.toHexString((b&255)+256).substring(1));
        return item.hash.contentEquals(hex);
    }
    static void optional(File dir, Item item) throws Exception {
        new ResourcePool(dir,new Item[]{item}, ignored -> {}).fetch(item,false,true);
    }

    private void fetch(Item item, boolean updateApk) throws Exception {
        fetch(item, updateApk, false);
    }

    private void fetch(Item item, boolean updateApk, boolean optional) throws Exception {
        File destination=new File(root,item.name);
        Files.createDirectories(destination.getParentFile().toPath());
        if(valid(destination,item)){ update(item,item.bytes); return; }
        File temp=new File(destination.getPath()+".part");
        for(int attempt=0;attempt<3;attempt++) {
            if(Thread.interrupted()) throw new InterruptedException();
            if (optional && task.offline) return;
            if (!updateApk) task.check();
            HttpURLConnection c=(HttpURLConnection)new URL(item.url).openConnection();
            try {
                long start=temp.length();
                if(start>=item.bytes) start=0;
                c.setConnectTimeout(optional ? 3000 : 15000);
                c.setReadTimeout(optional ? 5000 : 30000);
                if (updateApk) c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent","Songxu-Verity (Android)");
                c.setRequestProperty("Accept-Encoding","identity");
                if(start>0) c.setRequestProperty("Range","bytes="+start+"-");
                int code=c.getResponseCode();
                if(code==200) start=0;
                else if(code!=206 || !String.valueOf(c.getHeaderField("Content-Range")).startsWith("bytes "+start+"-")){
                    if(code==416) temp.delete();
                    throw new IOException("HTTP "+code+" "+item.name);
                }
                try(InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(temp,start>0)) {
                    byte[] buf=new byte[131072];
                    for(int n;(n=in.read(buf))!=-1;) {
                        if(Thread.interrupted()) throw new InterruptedException();
                        if (!updateApk) { task.check(); task.received(n); }
                        start+=n;
                        if(start>item.bytes) throw new IOException(item.name+" 超出预期大小");
                        out.write(buf,0,n);
                        update(item,start);
                    }
                }
                if(temp.length()<item.bytes) throw new EOFException(item.name+" 下载中断");
                if(!valid(temp,item)) {temp.delete();throw new IOException(item.name+" 校验失败");}
                Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch(IOException failure) {
                if(optional || attempt==2) throw failure;
                if (task.active && !updateApk) task.retry(attempt+1);
                else Thread.sleep(600L*(attempt+1));
            } finally {c.disconnect();}
        }
    }
    // One caller thread owns the partial APK. It must never hold the game download lock.
    private static final Object apkLock = new Object();

    static void downloadApk(File root, Item item, Consumer<String> report) throws Exception {
        synchronized (apkLock) {
            new ResourcePool(root, new Item[]{item}, report).fetch(item, true);
        }
    }
    public static synchronized void download(File root,Item[] items,Consumer<String> report) throws Exception {
        ResourcePool job=new ResourcePool(root,items,report);
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(6,items.length));
        try {
            List<Callable<Void>> tasks=new ArrayList<>();
            for(Item item:items) tasks.add(()->{job.fetch(item,false);return null;});
            for(Future<Void> result:pool.invokeAll(tasks)) result.get();
        } finally {pool.shutdownNow();}
    }
}
