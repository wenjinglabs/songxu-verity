package cn.songxu.start;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import cn.songxu.download.ParallelFile;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;

final class Engine {
    private static final String URL = "https://dl.ggaag.com/verity/releases/" + EngineInfo.VERSION
            + "/engine-" + EngineInfo.DIGEST + ".apk";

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

    static synchronized void prepare(Context context, IntConsumer progress) throws Exception {
        File file=apk(context);
        new ParallelFile(file,URL,EngineInfo.BYTES,EngineInfo.DIGEST,progress).download(true);
        cn.songxu.download.Transfer job=cn.songxu.download.Transfer.current();
        job.phase("检查启动组件签名","确认文件来自 Verity",0,true);
        checkSigner(context,file);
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
