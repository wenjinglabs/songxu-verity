package com.tungsten.fcl.activity

import android.content.Context
import com.tungsten.fcl.util.RuntimeUtils
import com.tungsten.fclauncher.utils.FCLPath
import java.io.File
import java.util.zip.ZipFile

internal object VerityRuntime {
    private const val base = "https://raw.githubusercontent.com/FCL-Team/FoldCraftLauncher/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd/FCL/"
    private const val prefix = "assets/app_runtime/lwjgl/3.3.3/natives/arm64-v8a/"
    @Synchronized fun install(context: Context, progress: (String) -> Unit) {
        val root = File(FCLPath.RUNTIME_DIR)
        val items = context.assets.open("verity-runtime.txt").bufferedReader().useLines { lines ->
            lines.map {
                val (name, size, hash, url) = it.split(" ")
                ResourcePool.Item(name, size.toLong(), base + url, hash)
            }.toList().toTypedArray()
        }
        val missing = items.filterNot { ResourcePool.valid(root.resolve(it.name()), it) }
        if (missing.isNotEmpty()) {
            val pack = root.resolve("runtime-arm64-v1.zip")
            try {
                cn.songxu.download.ParallelFile(pack,
                    "https://dl.ggaag.com/verity/packs/v1/runtime-arm64-v1.zip",
                    61810639L, "18386d08bc8732ea038036f8e5e17541d6c609a74510ef180adc77173d37a7b6"
                ) { progress("正在准备游戏 $it%") }.download(false)
                ZipFile(pack).use { zip ->
                    for (item in missing) {
                        val target = root.resolve(item.name())
                        val partial = File(target.path + ".part")
                        target.parentFile!!.mkdirs()
                        val entry = checkNotNull(zip.getEntry(item.name()))
                        check(entry.size == item.bytes())
                        zip.getInputStream(entry).use { input -> partial.outputStream().use { input.copyTo(it) } }
                        check(ResourcePool.valid(partial, item))
                        check(partial.renameTo(target))
                    }
                }
                pack.delete()
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Verity", "Retrying from upstream", e)
                ResourcePool.download(root, missing.toTypedArray()) { progress("正在准备游戏 "+it.substringBefore("%")+"%") }
            }
        }
        val aar = root.resolve("archives/lwjgl.aar")
        ZipFile(aar).use { zip ->
            val files = zip.entries().asSequence().filter { it.name.startsWith(prefix) && !it.isDirectory }.toList()
            check(files.isNotEmpty())
            for (entry in files) {
                val file = root.resolve("lwjgl/3.3.3/natives/arm64-v8a/" + entry.name.substringAfterLast('/'))
                if (file.length() == entry.size) continue
                file.parentFile!!.mkdirs()
                val part = File(file.path + ".part")
                zip.getInputStream(entry).use { input -> part.outputStream().use { input.copyTo(it) } }
                check(part.renameTo(file))
            }
        }
        for (number in listOf(8,17)) {
            val src = root.resolve("archives/jre$number")
            val target = root.resolve("java/jre$number")
            val marker = target.resolve(".verity-ready")
            val revision = items.filter { it.name().startsWith("archives/jre$number/") }.joinToString { it.hash() }
            if (marker.isFile && marker.readText() == revision && target.resolve("release").isFile &&
                target.walkTopDown().any { it.name == "libjvm.so" && it.length()>0 }) continue
            progress("快准备好了…")
            check(target.deleteRecursively())
            for (name in listOf("universal.tar.xz","bin-arm64.tar.xz")) {
                src.resolve(name).inputStream().use { RuntimeUtils.uncompressTarXZ(it, target) }
            }
            RuntimeUtils.patchJava(context, target.absolutePath)
            src.resolve("version").copyTo(target.resolve("version"),true)
            marker.writeText(revision)
        }
    }
}
