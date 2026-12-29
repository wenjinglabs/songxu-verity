package com.tungsten.fcl.activity;

import java.io.*;
import com.tungsten.fcl.activity.ResourcePool.Item;
import java.nio.file.*;
import cn.songxu.download.Transfer;
import java.util.function.Consumer;

public final class VerityMods {
    private static final Item[] files = {
        new Item("verity-6.0.0.jar", 256881551,
            "https://cdn.modrinth.com/data/on1Y0osD/versions/BAk03uPV/verity-6.0.0.jar",
            "22384b084383b0f6e6eb6b8d6de201068ea7ba3674ea37b742f4688a5bf18d9ae970f9c08b69337d2b8b3cef03359f412ea40543fb507b107cf833b459086b08"),
        new Item("geckolib-forge-1.20.1-4.8.6.jar", 1045192,
            "https://cdn.modrinth.com/data/8BmcQJ2H/versions/l8N3pwg6/geckolib-forge-1.20.1-4.8.6.jar",
            "48492c749e3ef4ed12ee4211430e51b67c4aa05ac022fe18b498686769b430b2de925966b6739d6f277fa8c25dc92028892e4e4259d90f1816ce1415cd37113e"),
        new Item("yet_another_config_lib_v3-3.6.6+1.20.1-forge.jar", 1105891,
            "https://cdn.modrinth.com/data/1eAoo2KR/versions/sCWgXDYQ/yet_another_config_lib_v3-3.6.6%2B1.20.1-forge.jar",
            "7fdd923ae94c1ada9bf0524f21cdfbb4f870ea93b26d02f369829585892fc5a2f61e60f43a6686ee611ff11bde8f123f178279e2de453c8fb320264153a0e8d9")
    };

    private static final Item[] optimizations = {
        new Item("ferritecore-6.0.1-forge.jar", 123034,
            "https://cdn.modrinth.com/data/uXXizFIs/versions/DG5Fn9Sz/ferritecore-6.0.1-forge.jar",
            "a1960a7c03dc32d4ccaccaf28afdd9b078758bbd62d15a91d4039a83fa9397a098e89b69591f6bd5190254d9ee97e502504154b9aec764adb8c65f000b75ba2c"),
        new Item("modernfix-forge-5.29.2+mc1.20.1.jar", 1047386,
            "https://cdn.modrinth.com/data/nmDcB62a/versions/GFNpglP1/modernfix-forge-5.29.2%2Bmc1.20.1.jar",
            "941ace08fecf4d2a9405baf4d9194c4f6f648a5256fd01cec4c3334d2f66065410ed2251057b0e3fb0704c43d56f6498abd098efd3cb23cd7ada3a8e6ed912ba")
    };

    // This small Forge client hook is independent of the optional local chat session.
    public static void installDisplay(android.content.Context context, File root) throws IOException {
        Path target = root.toPath().resolve("mods/songxu-display.jar");
        byte[] asset;
        try (InputStream in = context.getAssets().open("songxu-display.jar")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) != -1;) bytes.write(buffer, 0, n);
            asset = bytes.toByteArray();
        }
        if (Files.isRegularFile(target) && Files.size(target) == asset.length &&
                java.util.Arrays.equals(asset, Files.readAllBytes(target))) return;
        Path temp = Files.createTempFile(target.getParent(), "display", ".tmp");
        try {
            Files.write(temp, asset);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static boolean present(File root) {
        for (Item item : files)
            if (new File(root, "mods/" + item.name()).length() != item.bytes()) return false;
        return true;
    }

    public static synchronized void prepare(File root, Consumer<String> report) throws Exception {
        File dir = new File(root, "mods");
        Item main = files[0];
        Transfer job=Transfer.current();
        try {
            downloadMain(dir, main, "https://dl.ggaag.com/verity/mods/6.0.0/verity-6.0.0.jar", report);
        } catch (IOException mirrorFailure) {
            job.check();
            if (Thread.currentThread().isInterrupted() || String.valueOf(mirrorFailure.getMessage()).contains("ENOSPC"))
                throw mirrorFailure;
            job.phase("下载 Verity","已切换至 Modrinth 官方源",main.bytes(),false);
            try {
                downloadMain(dir, main, main.url(), report);
            } catch (IOException unavailable) {
                if (!String.valueOf(unavailable.getMessage()).contains("Range mismatch, HTTP 200")) throw unavailable;
                job.phase("下载 Verity","当前线路仅支持普通下载",main.bytes(),false);
                ResourcePool.download(dir, new Item[]{main}, report);
            }
        }
        job.phase("下载模组配套文件","角色动画和对话设置",files[1].bytes()+files[2].bytes(),false);
        ResourcePool.download(dir, new Item[]{files[1],files[2]}, text -> report.accept("99%"));
        for (Item item : optimizations) {
            String id=item.name().split("-")[0];
            File[] existing=dir.listFiles((d,n) -> n.toLowerCase(java.util.Locale.ROOT).startsWith(id+"-")
                    && n.endsWith(".jar") && !n.equals(item.name()));
            if (existing!=null && existing.length>0) continue;
            String label=id.equals("ferritecore") ? "FerriteCore" : "ModernFix";
            job.phase("准备性能优化模组",label,item.bytes(),false);
            try {
                ResourcePool.optional(dir,item);
            } catch (InterruptedException | java.util.concurrent.CancellationException e) {
                throw e;
            } catch (Exception unavailable) {
                // Offline play must remain available. Retry optional downloads at the next launch.
                if (job.stopped) throw new Transfer.Stopped();
            }
        }
        job.phase("应用流畅画面设置","正在适配这台手机",0,true);
        report.accept("100%");
        File options = new File(root, "options.txt");
        if (options.createNewFile()) {
            try (Writer out = new FileWriter(options)) {
                out.write("lang:zh_cn\n");
            }
        }
    }

    // Both origins share the same resumable parts, archive index and pinned SHA-512.
    private static void downloadMain(File dir, Item main, String url, Consumer<String> report) throws Exception {
        new cn.songxu.download.ParallelFile(new File(dir, main.name()), url, main.bytes(), main.hash(),
            percent -> report.accept(Math.min(99,percent)+"%")).download(false);
    }
}
