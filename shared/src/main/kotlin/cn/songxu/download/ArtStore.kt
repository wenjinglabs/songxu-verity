package cn.songxu.download

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// These small, independent WebPs are shared by the starter and launcher processes.
// Their downloads must never start, block or alter a game transfer.
internal object ArtStore {
    private const val base = "https://dl.ggaag.com/verity/art/v1/"
    private class Layer(val file: String, val size: Int, val sha: String) {
        private val digest = ByteArray(32) { sha.substring(2*it,2*it+2).toInt(16).toByte() }
        private fun decode(bytes: ByteArray): ImageBitmap? {
            if (bytes.size != size || !MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(bytes))) return null
            return BitmapFactory.decodeByteArray(bytes,0,size)?.asImageBitmap()
        }

        fun read(dir: File, fetch: Boolean): ImageBitmap? {
            val target = File(dir,sha)
            if (target.length() == size.toLong()) {
                try { decode(target.readBytes())?.let { return it } } catch (_: IOException) {}
            }
            if (!fetch) return null
            val connection = URL(base+file).openConnection() as HttpsURLConnection
            val bytes = ByteArray(size)
            try {
                connection.instanceFollowRedirects=false
                connection.connectTimeout=4500
                connection.readTimeout=9000
                connection.setRequestProperty("Accept-Encoding","identity")
                if (connection.responseCode != 200) return null
                connection.inputStream.buffered().use { stream ->
                    var offset=0
                    while (offset<size) {
                        val n=stream.read(bytes,offset,size-offset)
                        if (n<=0) return null
                        offset+=n
                    }
                }
            } finally { connection.disconnect() }
            val image=decode(bytes) ?: return null
            try {
                dir.mkdirs()
                val temp=File.createTempFile("art-", ".part", dir)
                try {
                    temp.writeBytes(bytes)
                    Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                } finally { temp.delete() }
            } catch (_: IOException) { /* A full cache should not prevent displaying the picture. */ }
            return image
        }
    }

    private val scenes = listOf(
        listOf(
            Layer("cover-180.webp", 2670, "cff7ea8f14ef391d94693b7fa5b06f62c20d3a1ef06bbb5a4aecc61f9c06fa99"),
            Layer("cover-480.webp", 12242, "6b1fadbeb606e5429469534eec46d727bacb37a1e3dada9fed76985d52eb22cc"),
            Layer("cover-1080.webp", 75354, "a2422bac3b30d9bab753cd907f210aea1d1c02343b3c4fb906875fd8ad22a566")
        ),
        listOf(
            Layer("cabin-180.webp", 3884, "24fbe8e440dbbad008ec55dc76f4ffb9dd89c55b750b08c9ae3768658a87ad4c"),
            Layer("cabin-480.webp", 18166, "1edd38446cdd67d619e765b87097fdabd7591a87c878f2adbd16d6ac01fc9577"),
            Layer("cabin-1080.webp", 110208, "7971e82825b052e245b9fdb4c13126fe41f71e9c722d8414a503c648478ea31e")
        )
    )

    // Keep one best image per scene in the process; the next Activity can use it on frame one.
    private data class Cached(val level: Int, val image: ImageBitmap)
    private val memory = arrayOfNulls<Cached>(scenes.size)
    fun current(index: Int): ImageBitmap? = memory[index]?.image

    // Called on the Compose dispatcher. Only disk and network work move to IO.
    suspend fun load(directory: File, index: Int, online: Boolean,
                     localReady: () -> Unit = {}, show: (ImageBitmap) -> Unit) {
        val layers=scenes[index]
        var best=memory[index]?.level ?: -1
        memory[index]?.let { show(it.image) }
        suspend fun tryLayer(level: Int, fetch: Boolean): Boolean {
            currentCoroutineContext().ensureActive()
            val image=withContext(Dispatchers.IO) {
                try { layers[level].read(directory,fetch) }
                catch (_: IOException) { null }
                catch (_: SecurityException) { null }
            } ?: return false
            val cached=memory[index]
            if (cached==null || level>cached.level) memory[index]=Cached(level,image)
            val top=checkNotNull(memory[index])
            show(top.image)
            best=top.level
            return true
        }
        // Never replace a sharp cached picture with an earlier stage.
        for (i in layers.lastIndex downTo best+1) if (tryLayer(i,false)) break
        localReady()
        if (!online) return
        for (backoff in listOf(0L, 2500L, 12000L, 45000L)) {
            if (best==layers.lastIndex) return
            delay(backoff)
            for (i in best+1..layers.lastIndex) tryLayer(i,true)
        }
    }
}
