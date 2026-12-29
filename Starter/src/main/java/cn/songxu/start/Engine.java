package cn.songxu.start;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import cn.songxu.download.ParallelFile;
import cn.songxu.download.BinaryDelta;
import cn.songxu.download.Transfer;
import android.net.ConnectivityManager;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import cn.songxu.download.ComponentFiles;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;

final class Engine {
    static File directory(File noBackup) { return new File(noBackup,"engine/"+EngineInfo.VERSION); }

    static File apk(Context context) {
        if (Build.VERSION.SDK_INT < 30) return new File(context.getCacheDir(),"verity-updates/engine.apk");
        return new File(directory(context.getNoBackupFilesDir()),"engine.apk");
    }

    static boolean local(Context context) {
        return apk(context).length()==EngineInfo.BYTES;
    }

    @SuppressWarnings("deprecation")
    private static void checkSigner(Context context, File file) throws Exception {
        PackageManager pm=context.getPackageManager();
        PackageInfo own=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo core=pm.getPackageArchiveInfo(file.toString(),PackageManager.GET_SIGNING_CERTIFICATES);
        if (core==null || !own.packageName.equals(core.packageName) ||
            core.getLongVersionCode()!=own.getLongVersionCode() || !EngineInfo.VERSION.equals(core.versionName) ||
            own.signingInfo==null || core.signingInfo==null ||
            own.signingInfo.getApkContentsSigners().length!=1 ||
            !Arrays.equals(own.signingInfo.getApkContentsSigners(),core.signingInfo.getApkContentsSigners()))
            throw new SecurityException("Unexpected engine signature or version");
    }

    private static boolean validLib(File dir,String[] lib) throws IOException {
        File file=new File(dir,lib[0]);
        return !file.canWrite() && !Files.isSymbolicLink(file.toPath()) &&
            ParallelFile.valid(file, Long.parseLong(lib[1]), lib[2]);
    }

    static void verify(File dir) throws IOException {
        File core=new File(dir,"engine.apk");
        File nativeDir=new File(dir,"lib");
        String[] names=nativeDir.list();
        if (core.canWrite() || Files.isSymbolicLink(core.toPath()) || Files.isSymbolicLink(nativeDir.toPath()) ||
                !ParallelFile.valid(core,EngineInfo.BYTES,EngineInfo.DIGEST) ||
                names==null || names.length!=EngineInfo.LIBS.length)
            throw new IOException("Missing or invalid engine");
        for (String row : EngineInfo.LIBS)
            if (!validLib(nativeDir,row.split(" "))) throw new IOException("Engine library mismatch");
    }

    static final class FullRequired extends IOException {}

    // The signed starter pins the exact old APK, patch and reconstructed APK hashes.
    // Android 10 keeps the last engine in the installer cache instead of a versioned directory.
    private static final class Patch {
        final File base;
        final long baseBytes, bytes;
        final String baseHash, hash;
        Patch(Context context, String row) {
            String[] parts=row.split(" ");
            base=Build.VERSION.SDK_INT < 30 ? apk(context) :
                    new File(context.getNoBackupFilesDir(),"engine/"+parts[0]+"/engine.apk");
            baseBytes=Long.parseLong(parts[1]);
            baseHash=parts[2];
            bytes=Long.parseLong(parts[3]);
            hash=parts[4];
        }
    }

    private static Patch candidate(Context context) {
        for (String row : EngineInfo.DELTAS) {
            Patch patch=new Patch(context,row);
            if (patch.base.isFile() && patch.base.length()==patch.baseBytes && patch.bytes<EngineInfo.BYTES &&
                    !Files.isSymbolicLink(patch.base.toPath()) && !Files.isSymbolicLink(patch.base.getParentFile().toPath()))
                return patch;
        }
        return null;
    }

    static long updateBytes(Context context) {
        Patch patch=candidate(context);
        return patch==null ? EngineInfo.BYTES : patch.bytes;
    }

    private static boolean merge(File target, Patch patch, Transfer job) throws Exception {
        job.phase("检查旧版本","查找可以继续使用的文件",0,true);
        if (!ParallelFile.valid(patch.base,patch.baseBytes,patch.baseHash)) return false;
        String name="engine-"+patch.hash+".vdp";
        File delta=new File(target.getParentFile(),name);
        job.phase("下载变化的部分","",patch.bytes,false);
        try {
            new ParallelFile(delta,"https://dl.ggaag.com/verity/releases/"+EngineInfo.VERSION+"/"+name,
                    patch.bytes,patch.hash,ignored -> {}).download(false);
        } catch (IOException failed) {
            // Keep resumable pieces on transient network failures. Only unusable patches
            // should switch a small transfer to a full download without a manual retry.
            String reason=String.valueOf(failed.getMessage());
            if (reason.contains("HTTP 404") || reason.contains("HTTP 410") ||
                    reason.contains("Integrity check failed") || reason.contains("Range mismatch, HTTP 200"))
                return false;
            throw failed;
        }
        job.phase("合并更新","正在复用本机文件，不消耗流量",EngineInfo.BYTES,true);
        try {
            BinaryDelta.apply(patch.base,delta,target,EngineInfo.BYTES,EngineInfo.DIGEST,true,job::advance);
        } catch (IOException failure) {
            if (job.stopped || Thread.currentThread().isInterrupted() ||
                    String.valueOf(failure.getMessage()).contains("ENOSPC")) throw failure;
            delta.delete();
            return false;
        }
        delta.delete();
        return true;
    }

    private static void assemble(File file, Transfer job) throws Exception {
        File directory=new File(file.getParentFile(),"components");
        List<File> pieces=ComponentFiles.fetch(directory,"下载启动组件",Arrays.asList(EngineInfo.PARTS));
        job.phase("合并启动组件","正在整理画面、声音和触控文件",EngineInfo.BYTES,true);
        File temp=new File(directory,"joining");
        Files.deleteIfExists(temp.toPath());
        try {
            try (FileOutputStream out=new FileOutputStream(temp)) {
                if (!temp.setReadOnly()) throw new IOException("Cannot protect module");
                byte[] buffer=new byte[131072];
                for (File piece:pieces) {
                    try (InputStream input=new FileInputStream(piece)) {
                        for (int n; (n=input.read(buffer))!=-1;) {
                            out.write(buffer,0,n);
                            job.advance(n);
                        }
                    }
                }
                out.getFD().sync();
            }
            job.phase("检查启动组件","确认所有组件都已下载完整",0,true);
            if (!ParallelFile.valid(temp,EngineInfo.BYTES,EngineInfo.DIGEST))
                throw new IOException("Integrity check failed");
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            for (File piece:pieces) piece.delete();
            directory.delete();
        } finally { temp.delete(); }
    }

    static synchronized void prepare(Context context, boolean forceFull) throws Exception {
        File file=apk(context);
        Transfer job=Transfer.current();
        Patch patch=forceFull || local(context) ? null : candidate(context);
        if (patch==null || !merge(file,patch,job)) {
            if (patch!=null) {
                if (job.stopped || Thread.currentThread().isInterrupted()) throw new Transfer.Stopped();
                ConnectivityManager network=context.getSystemService(ConnectivityManager.class);
                if (network==null || network.isActiveNetworkMetered()) throw new FullRequired();
                job.phase("下载完整启动组件","旧文件无法复用",EngineInfo.BYTES,false);
            }
            job.phase("检查启动组件","已准备好的组件会直接使用",0,true);
            if (file.canWrite() || !ParallelFile.valid(file,EngineInfo.BYTES,EngineInfo.DIGEST))
                assemble(file,job);
        }
        if (job.stopped) throw new Transfer.Stopped();
        job.phase("检查启动组件签名","确认文件来自 Verity",0,true);
        checkSigner(context,file);
        // Remove abandoned patch pieces only after either update path has a verified target.
        for (String row : EngineInfo.DELTAS) {
            String hash=row.split(" ")[4];
            File delta=new File(file.getParentFile(),"engine-"+hash+".vdp");
            delta.delete();
            File parts=new File(delta.getPath()+"."+hash.substring(0,16)+".parts");
            if (parts.isDirectory() && !Files.isSymbolicLink(parts.toPath())) {
                File[] chunks=parts.listFiles();
                if (chunks!=null) for (File chunk : chunks)
                    if (chunk.getName().matches("[0-9]+[.]part|assembling")) chunk.delete();
                parts.delete();
            }
        }
        if (Build.VERSION.SDK_INT < 30) return;
        File nativeDir=new File(file.getParentFile(),"lib");
        Files.createDirectories(nativeDir.toPath());
        if (Files.isSymbolicLink(nativeDir.toPath())) throw new IOException("Unsafe directory");
        Set<String> names=new HashSet<>();
        try (ZipFile zip=new ZipFile(file)) {
            byte[] buf=new byte[131072];
            long bytes=0;
            for (String row : EngineInfo.LIBS) bytes+=Long.parseLong(row.split(" ")[1]);
            job.phase("解压启动组件","准备画面、声音和触控",bytes,true);
            for (String row : EngineInfo.LIBS) {
                String[] lib=row.split(" ");
                names.add(lib[0]);
                if (validLib(nativeDir,lib)) { job.advance(Long.parseLong(lib[1])); continue; }
                ZipEntry entry=zip.getEntry("lib/arm64-v8a/"+lib[0]);
                if (entry==null || entry.getSize()!=Long.parseLong(lib[1])) throw new IOException("Missing library");
                File tmp=new File(file.getParentFile(),"native.tmp");
                Files.deleteIfExists(tmp.toPath());
                try (InputStream in=zip.getInputStream(entry); FileOutputStream out=new FileOutputStream(tmp)) {
                    if (!tmp.setReadOnly()) throw new IOException("Cannot protect library");
                    for (int n; (n=in.read(buf))!=-1;) { out.write(buf,0,n); job.advance(n); }
                }
                Files.move(tmp.toPath(),new File(nativeDir,lib[0]).toPath(),
                    StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }
        }
        job.phase("整理启动组件","即将准备游戏环境",0,true);
        File[] old=nativeDir.listFiles();
        if (old!=null) for (File f : old) if (!names.contains(f.getName())) Files.delete(f.toPath());
        // Keep save data, installed runtimes and unrelated caches. Remove only obsolete module copies.
        File[] versions=file.getParentFile().getParentFile().listFiles();
        if (versions!=null) for (File v : versions) {
            if (v.getName().matches("[0-9]+[.][0-9]+[.][0-9]+") && !v.equals(file.getParentFile())
                    && !Files.isSymbolicLink(v.toPath())) {
                File lib=new File(v,"lib");
                File[] files=lib.listFiles();
                if (files!=null && !Files.isSymbolicLink(lib.toPath()))
                    for (File f : files) if (f.getName().endsWith(".so")) f.delete();
                lib.delete();
                new File(v,"engine.apk").delete();
                v.delete();
            }
        }
    }
}
