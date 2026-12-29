package cn.songxu.download;

import java.io.*;
import java.nio.file.*;
import java.util.zip.GZIPInputStream;
import java.util.function.LongConsumer;

/**
 * VDP1 reconstructs an already signed APK bit-for-bit. The input cannot select paths,
 * sizes or destinations. Only reuse bytes from a verified local base and literal data.
 */
public final class BinaryDelta {
    private BinaryDelta() {}

    public static void apply(File base, File patch, File target, long size, String hash,
                             boolean readOnly, LongConsumer progress) throws IOException {
        if (size <= 0 || size > 300_000_000L || !hash.matches("[0-9a-f]{64}") ||
                Files.isSymbolicLink(base.toPath()) || Files.isSymbolicLink(patch.toPath()))
            throw new IOException("Invalid update inputs");
        File tmp = new File(target.getParentFile(), target.getName()+".rebuild");
        Files.deleteIfExists(tmp.toPath());
        try {
            try (RandomAccessFile source = new RandomAccessFile(base, "r");
                 DataInputStream delta = new DataInputStream(new BufferedInputStream(
                         new GZIPInputStream(new FileInputStream(patch), 65536),65536));
                 FileOutputStream out = new FileOutputStream(tmp)) {
                if (readOnly && !tmp.setReadOnly()) throw new IOException("Cannot protect update");
                if (delta.readInt() != 0x56445031 || delta.readInt() != size)
                    throw new IOException("Invalid update format");
                long left = size;
                int commands = 0;
                byte[] buf = new byte[65536];
                while (left > 0) {
                    int op = delta.readInt();
                    long length = Math.abs((long) op);
                    if (length == 0 || length > left || ++commands > 250000)
                        throw new IOException("Invalid update length");
                    if (op < 0) {
                        int offset = delta.readInt();
                        if (offset < 0 || offset + length > source.length())
                            throw new IOException("Invalid source range");
                        source.seek(offset);
                    }
                    while (length > 0) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        int n = (int) Math.min(length, buf.length);
                        if (op < 0) source.readFully(buf, 0, n);
                        else delta.readFully(buf, 0, n);
                        out.write(buf, 0, n);
                        length -= n;
                        left -= n;
                        progress.accept(n);
                    }
                }
                if (delta.read() != -1) throw new IOException("Unexpected trailing update data");
                out.getFD().sync();
            }
            if (!ParallelFile.valid(tmp,size,hash)) throw new IOException("Rebuilt APK mismatch");
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { tmp.delete(); }
    }
}
