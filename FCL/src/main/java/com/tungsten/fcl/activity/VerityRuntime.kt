package com.tungsten.fcl.activity

import android.content.Context
import com.tungsten.fcl.util.RuntimeUtils
import com.tungsten.fclauncher.utils.FCLPath
import cn.songxu.download.Transfer
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile

internal object VerityRuntime {
    private const val base = "https://raw.githubusercontent.com/FCL-Team/FoldCraftLauncher/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd/FCL/"
    private const val prefix = "assets/app_runtime/lwjgl/3.3.3/natives/arm64-v8a/"
    // Count bytes read from the input archive, including both parts of each runtime.
    private class Counted(input: InputStream, val job: Transfer) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) job.advance(1) }
        override fun read(buf: ByteArray, off: Int, len: Int): Int =
            super.read(buf, off, len).also { if (it > 0) job.advance(it.toLong()) }
    }

    @Synchronized fun install(context: Context, downloading: () -> Unit, progress: (String) -> Unit) {
        val root = File(FCLPath.RUNTIME_DIR)
        val items = context.assets.open("verity-runtime.txt").bufferedReader().useLines { lines ->
            lines.map {
                val (name, size, hash, url) = it.split(" ")
                ResourcePool.Item(name, size.toLong(), base + url, hash)
            }.toList().toTypedArray()
        }
        val job = Transfer.current()
        job.phase("检查游戏环境", "已准备好的文件会直接使用", items.sumOf { it.bytes() }, true)
        val missing = items.filterNot { ResourcePool.valid(root.resolve(it.name()), it, job) }
        if (missing.isNotEmpty()) {
            downloading()
            try {
                val pending = missing.associateBy { it.name() }.toMutableMap()
                val packs = cn.songxu.download.RuntimePack.fetch(context, pending.keys)
                job.phase("解压游戏环境", "正在安装画面和运行组件", missing.sumOf { it.bytes() }, true)
                for ((index, pack) in packs.withIndex()) {
                    job.detail = "正在解压第 ${index + 1} / ${packs.size} 个组件"
                    ZipFile(pack).use { zip ->
                        for (item in missing) {
                            val entry = zip.getEntry(item.name()) ?: continue
                            val target = root.resolve(item.name())
                            val partial = File(target.path + ".part")
                            target.parentFile!!.mkdirs()
                            check(entry.size == item.bytes())
                            zip.getInputStream(entry).use { input -> partial.outputStream().use { Counted(input, job).copyTo(it, 131072) } }
                            check(ResourcePool.valid(partial, item))
                            check(partial.renameTo(target))
                            pending.remove(item.name())
                        }
                    }
                    pack.delete()
                }
                check(pending.isEmpty())
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                // Keep partial downloads on temporary outages. Only a missing or unusable
                // remote object should trigger the secondary source.
                if (e is java.io.IOException && listOf("HTTP 404","HTTP 410","HTTP 200","Integrity check failed")
                        .none { e.message.orEmpty().contains(it) }) throw e
                android.util.Log.w("Verity", "Retrying from upstream", e)
                job.phase("下载缺少的运行文件", "已切换下载线路", missing.sumOf { it.bytes() }, false)
                ResourcePool.download(root, missing.toTypedArray()) { progress("正在检查运行文件…") }
            }
        }
        val aar = root.resolve("archives/lwjgl.aar")
        ZipFile(aar).use { zip ->
            val files = zip.entries().asSequence().filter { it.name.startsWith(prefix) && !it.isDirectory }.toList()
            check(files.isNotEmpty())
            job.phase("解压画面组件", "准备横屏显示", files.sumOf { it.size }, true)
            for (entry in files) {
                val file = root.resolve("lwjgl/3.3.3/natives/arm64-v8a/" + entry.name.substringAfterLast('/'))
                if (file.length() == entry.size) { job.advance(entry.size); continue }
                file.parentFile!!.mkdirs()
                val part = File(file.path + ".part")
                zip.getInputStream(entry).use { input -> part.outputStream().use { Counted(input, job).copyTo(it, 131072) } }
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
            val parts = listOf("universal.tar.xz", "bin-arm64.tar.xz").map { src.resolve(it) }
            val step = if (number == 8) "1 / 2" else "2 / 2"
            job.phase("解压运行环境 · $step", "正在展开压缩包，无需联网", parts.sumOf { it.length() }, true)
            check(target.deleteRecursively())
            for (part in parts) {
                Counted(part.inputStream(), job).use { RuntimeUtils.uncompressTarXZ(it, target) }
            }
            job.phase("安装运行环境 · $step", "正在适配这台手机", 0, true)
            RuntimeUtils.patchJava(context, target.absolutePath)
            src.resolve("version").copyTo(target.resolve("version"),true)
            marker.writeText(revision)
        }
        job.phase("打开首页", "游戏环境已就绪", 0, true)
    }
}
