import cn.songxu.download.ParallelFile;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** In-memory range server. Run as a separate JVM. No network access required. */
public class CheckParallel {
    static final int BLOCK=4*1024*1024;
    static final byte[] bytes=new byte[8*BLOCK+32109];
    static final CountDownLatch simultaneous=new CountDownLatch(8);
    static final AtomicInteger active=new AtomicInteger(), peak=new AtomicInteger(), calls=new AtomicInteger();
    static final Set<Integer> starts=ConcurrentHashMap.newKeySet();
    static boolean wrongRange;

    static class Response extends HttpURLConnection {
        int low,high,base;
        boolean connectedHere;
        Response(URL url) { super(url); }
        @Override public void connect() {}
        @Override public boolean usingProxy() { return false; }
        @Override public void disconnect() { if (connectedHere) active.decrementAndGet(); }
        @Override public int getResponseCode() throws IOException {
            String[] range=getRequestProperty("Range").substring(6).split("-");
            low=Integer.parseInt(range[0]);
            high=Integer.parseInt(range[1]);
            base=url.getPath().equals("/1.bin")?8*BLOCK:0;
            calls.incrementAndGet();
            starts.add(base+low);
            connectedHere=true;
            peak.accumulateAndGet(active.incrementAndGet(),Math::max);
            simultaneous.countDown();
            try { if (!simultaneous.await(6,TimeUnit.SECONDS)) throw new AssertionError("Expected eight requests"); }
            catch (InterruptedException ex) { throw new InterruptedIOException(); }
            return 206;
        }
        @Override public String getHeaderField(String name) {
            return "bytes "+(wrongRange?low+7:low)+"-"+high+"/"+Math.min(8*BLOCK,bytes.length-base);
        }
        @Override public long getContentLengthLong() { return high-low+1; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes,base+low,high-low+1); }
    }
    static void require(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? new URLStreamHandler() {
            protected URLConnection openConnection(URL url) { return new Response(url); }
        } : null);
        new Random(12).nextBytes(bytes);
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path temp=Files.createTempDirectory("verity-parallel-");
        try {
            File target=temp.resolve("pack").toFile();
            Path parts=Files.createDirectory(temp.resolve("pack."+hash.substring(0,16)+".parts"));
            Files.write(parts.resolve("0.part"),Arrays.copyOf(bytes,137));
            List<Integer> progress=new ArrayList<>();
            ParallelFile job=new ParallelFile(target,"https://example.invalid/{part}.bin",bytes.length,hash,progress::add);
            job.download(true);
            require(peak.get()==8 && starts.contains(137) && !starts.contains(0) && starts.contains(8*BLOCK));
            require(ParallelFile.valid(target,bytes.length,hash) && !target.canWrite());
            require(progress.get(progress.size()-1)==100);
            int before=calls.get();
            job.download(true);
            require(calls.get()==before);
            Files.delete(target.toPath());
            Files.createDirectories(parts);
            Files.write(parts.resolve("0.part"),new byte[BLOCK]);
            job.download(false);
            require(ParallelFile.valid(target,bytes.length,hash) && starts.contains(0));
            Files.writeString(target.toPath(),"previous");
            wrongRange=true;
            try { job.download(false); throw new AssertionError("Wrong Content-Range accepted"); }
            catch (IOException expected) { require(Files.readString(target.toPath()).equals("previous")); }
            System.out.println("PASS 8 lanes, byte resume, shard boundary, immutable output, offline reuse, corrupt part repair, bad range rejection");
        } finally {
            try (var walk=Files.walk(temp)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
