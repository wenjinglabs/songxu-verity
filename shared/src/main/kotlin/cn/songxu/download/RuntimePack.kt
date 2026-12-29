package cn.songxu.download

import android.content.Context
import java.io.File

object RuntimePack {
    fun fetch(context: Context, onProgress: (Int) -> Unit): File {
        val pack = File(context.getDir("runtime",Context.MODE_PRIVATE), "runtime-arm64-v1.zip")
        ParallelFile(pack,"https://dl.ggaag.com/verity/packs/v1/runtime-arm64-v1.zip",
            61810639L,"18386d08bc8732ea038036f8e5e17541d6c609a74510ef180adc77173d37a7b6"
        ) { onProgress(it) }.download(false)
        return pack
    }
}
