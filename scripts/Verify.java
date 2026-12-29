import java.io.*;
import java.nio.file.*;
import com.tungsten.fcl.activity.VerityMods;
public class Verify {
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("verity-test").toFile();
        File mods=new File(root,"mods");
        mods.mkdir();
        Files.writeString(new File(root,"options.txt").toPath(),"renderDistance:9\n");
        File save=new File(root,"saves/World/level.dat");
        save.getParentFile().mkdirs();
        Files.writeString(save.toPath(),"world");
        if (VerityMods.present(root)) throw new AssertionError("empty");
        VerityMods.prepare(root, s->{ if (s.startsWith("100%")) System.out.println(s); });
        if (!VerityMods.present(root)) throw new AssertionError("incomplete");
        File gecko=new File(mods,"geckolib-forge-1.20.1-4.8.6.jar");
        try(RandomAccessFile file=new RandomAccessFile(gecko,"rw")) { file.writeInt(0); }
        VerityMods.prepare(root,s->{ if (s.startsWith("100%")) System.out.println("repaired "+s); });
        java.net.ProxySelector.setDefault(new java.net.ProxySelector() {
            public java.util.List<java.net.Proxy> select(java.net.URI uri) {throw new AssertionError("Unexpected network: " + uri);}
            public void connectFailed(java.net.URI uri,java.net.SocketAddress address,IOException failure){throw new AssertionError(failure);}
        });
        VerityMods.prepare(root,s->{});
        System.out.println("Offline verification passed");
        if (!Files.readString(save.toPath()).equals("world") ||
                !Files.readString(new File(root,"options.txt").toPath()).equals("renderDistance:9\n"))
            throw new AssertionError("data loss");
        System.out.println("PASS");
        try(var paths=Files.walk(root.toPath())) {
            for (Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }
}
