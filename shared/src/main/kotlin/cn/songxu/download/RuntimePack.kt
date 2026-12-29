package cn.songxu.download

import android.content.Context
import java.io.File

object RuntimePack {
    fun fetch(context: Context, missing: Set<String>? = null): List<File> {
        val root = context.getDir("runtime", Context.MODE_PRIVATE)
        val legacy = File(root, "runtime-arm64-v1.zip")
        if (ParallelFile.valid(legacy, 61810639L, "18386d08bc8732ea038036f8e5e17541d6c609a74510ef180adc77173d37a7b6"))
            return listOf(legacy)
        val required = RuntimeIndex.PARTS.filter { row ->
            val names = row.split(" ").drop(3)
            if (missing != null) names.any { it in missing }
            else names.any { !root.resolve(it).isFile }
        }
        return ComponentFiles.fetch(root.resolve("components"), "下载游戏环境", required)
    }
}
