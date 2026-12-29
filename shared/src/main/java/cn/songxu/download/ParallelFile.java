package cn.songxu.download;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;

/** Immutable HTTPS objects. The caller supplies the exact size and the digest from the signed app. */
public final class ParallelFile {
    private static final int BLOCK = 4 * 1024 * 1024, LANES = 8;
    private static final int SHARD = 32 * 1024 * 1024;
    private final String url, digest;
    private final long size;
    private final File target, parts;
    private final IntConsumer progress;
    private boolean trackBytes=true;
    private java.util.function.LongConsumer grouped;
    ParallelFile withinGroup(java.util.function.LongConsumer listener) {
        grouped=listener;
        return withinGroup();
    }
    public ParallelFile withinGroup() { trackBytes=false; return this; }
    private final long[] counts;
    private int shown = -1;
    private volatile boolean cancelled;
    private final Transfer task=Transfer.current();
    private final Set<HttpURLConnection> live=ConcurrentHashMap.newKeySet();

    public ParallelFile(File target, String url, long size, String digest, IntConsumer progress) {
        if (!url.startsWith("https://") || size <= 0 || size > 1_073_741_824L ||
            !digest.matches("[0-9a-f]{40}|[0-9a-f]{64}|[0-9a-f]{128}")) throw new IllegalArgumentException();
        this.target = target;
        this.url = url;
        this.size = size;
        this.digest = digest;
        this.progress = progress;
        this.parts = new File(target.getParentFile(), target.getName() + "." + digest.substring(0,16) + ".parts");
        this.counts = new long[(int)((size+BLOCK-1)/BLOCK)];
    }

    private static MessageDigest hash(String expected) {
        try { return MessageDigest.getInstance(expected.length()==40 ? "SHA-1" : expected.length()==64 ? "SHA-256" : "SHA-512"); }
        catch (Exception impossible) { throw new AssertionError(impossible); }
    }
    private static boolean matches(MessageDigest hash, String digest) {
        StringBuilder hex = new StringBuilder();
        for (byte b : hash.digest()) hex.append(Integer.toHexString(256+(b&255)).substring(1));
        return digest.contentEquals(hex);
    }
    public static boolean valid(File file, long length, String expected) throws IOException {
        return valid(file,length,expected,null);
    }
    private static boolean valid(File file, long length, String expected, Transfer progress) throws IOException {
        if (!file.isFile() || file.length() != length) return false;
        MessageDigest md = hash(expected);
        byte[] buf = new byte[131072];
        try (InputStream in = new FileInputStream(file)) {
            for (int n; (n=in.read(buf))!=-1;) {
                md.update(buf,0,n);
                if (progress!=null) progress.advance(n);
            }
        }
        return matches(md,expected);
    }
    private File piece(int i) { return new File(parts,i+".part"); }
    private synchronized void report(int i, long count) {
        counts[i] = count;
        long sum=0;
        for (long v : counts) sum+=v;
        if (trackBytes) task.bytes(sum,size);
        if (grouped!=null) grouped.accept(sum);
        int percent=(int)Math.min(99,100*sum/size);
        if (percent>shown) { shown=percent; progress.accept(percent); }
    }
    private void check() throws InterruptedIOException {
        if (task.stopped) throw new Transfer.Stopped();
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
    private void block(int i) throws Exception {
        long offset=(long)i*BLOCK;
        long length=Math.min(BLOCK,size-offset);
        boolean split=url.contains("{part}");
        long shardStart=split ? (offset/SHARD)*SHARD : 0;
        long shardSize=split ? Math.min(SHARD,size-shardStart) : size;
        URL source=new URL(url.replace("{part}",Long.toString(offset/SHARD)));
        File dst=piece(i);
        if (dst.length()>length) Files.delete(dst.toPath());
        report(i,dst.length());
        int maxAttempts=task.active && (trackBytes || grouped!=null) ? 6 : 3;
        for (int attempt=1; attempt<=maxAttempts; attempt++) {
            check();
            long n=dst.length();
            if (n==length) return;
            long start=offset-shardStart+n, end=offset-shardStart+length-1;
            task.check();
            HttpURLConnection c=(HttpURLConnection)source.openConnection();
            live.add(c);
            try {
                c.setConnectTimeout(12000);
                c.setReadTimeout(20000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent","Songxu-Verity (Android)");
                c.setRequestProperty("Accept-Encoding","identity");
                c.setRequestProperty("Range","bytes="+start+"-"+end);
                int status=c.getResponseCode();
                String range="bytes "+start+"-"+end+"/"+shardSize;
                boolean whole=status==200 && start==0 && end==shardSize-1;
                if (!whole && (status!=206 || !range.equals(c.getHeaderField("Content-Range"))))
                    throw new IOException("Range mismatch, HTTP "+status);
                if (c.getContentLengthLong()!=-1 && c.getContentLengthLong()!=length-n)
                    throw new IOException("Invalid response length");
                try (InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(dst,true)) {
                    byte[] buf=new byte[65536];
                    while (n<length) {
                        check();
                        task.check();
                        int got=in.read(buf,0,(int)Math.min(length-n,buf.length));
                        if (got<0) throw new EOFException();
                        out.write(buf,0,got);
                        task.received(got);
                        report(i,n+=got);
                    }
                }
                return;
            } catch (IOException ex) {
                check();
                if (attempt==maxAttempts || ex.getMessage()!=null &&
                        (ex.getMessage().contains("Range mismatch, HTTP 200") || ex.getMessage().contains("ENOSPC"))) throw ex;
                c.disconnect();
                if (task.active) task.retry(attempt);
                else Thread.sleep(350L*attempt);
            } finally { live.remove(c); c.disconnect(); }
        }
    }
    private void clear() {
        for (int i=0; i<counts.length; i++) piece(i).delete();
        parts.delete();
    }
    private void fetch() throws Exception {
        Files.createDirectories(parts.toPath());
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(LANES,counts.length));
        CompletionService<Void> tasks=new ExecutorCompletionService<>(pool);
        try {
            for (int i=0;i<counts.length;i++) {
                int id=i;
                tasks.submit(() -> { block(id); return null; });
            }
            for (int i=0;i<counts.length;) {
                check();
                Future<Void> done=tasks.poll(250,TimeUnit.MILLISECONDS);
                if (done!=null) { done.get(); i++; }
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception ex) throw ex;
            throw e;
        } finally {
            cancelled=true;
            pool.shutdownNow();
            for (HttpURLConnection c:live) c.disconnect();
            pool.awaitTermination(40,TimeUnit.SECONDS);
            cancelled=false;
        }
    }
    private boolean assemble(boolean readOnly) throws IOException {
        if (trackBytes) task.phase("合并并校验文件", task.title, size, true);
        File temp=new File(parts,"assembling");
        Files.deleteIfExists(temp.toPath());
        byte[] buf=new byte[131072];
        MessageDigest md=hash(digest);
        try {
            try (FileOutputStream out=new FileOutputStream(temp)) {
                // Set permissions on the fresh inode before writing any executable bytes.
                if (readOnly && !temp.setReadOnly()) throw new IOException("Cannot protect module");
                for (int i=0;i<counts.length;i++) {
                    check();
                    try (InputStream in=new FileInputStream(piece(i))) {
                        for (int n; (n=in.read(buf))!=-1;) {
                            out.write(buf,0,n);
                            md.update(buf,0,n);
                            if (trackBytes) task.advance(n);
                        }
                    }
                }
                out.getFD().sync();
            }
            if (temp.length()!=size || !matches(md,digest)) return false;
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            return true;
        } finally { temp.delete(); }
    }
    public void download(boolean readOnly) throws Exception {
        String downloadTitle=task.title;
        if (trackBytes && target.isFile()) task.phase("校验已有文件", downloadTitle, size, true);
        if (valid(target,size,digest,trackBytes ? task : null) && (!readOnly || !target.canWrite())) {
            clear();
            if (trackBytes) task.bytes(size,size);
            progress.accept(100);
            return;
        }
        for (int round=0;round<2;round++) {
            if (trackBytes) task.phase(downloadTitle,"",size,false);
            Arrays.fill(counts,0);
            for(int i=0;i<counts.length;i++) {
                long length=Math.min(BLOCK,size-(long)i*BLOCK);
                if(piece(i).length()<=length) counts[i]=piece(i).length();
            }
            report(0,counts[0]);
            fetch();
            boolean ok=assemble(readOnly);
            clear();
            if (ok) { progress.accept(100); return; }
            shown=-1;
        }
        throw new IOException("Integrity check failed");
    }
}
