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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

// These small, independent WebPs are shared by the starter and launcher processes.
// Their downloads must never start, block or alter a game transfer.
internal object ArtStore {
    private const val base = "https://dl.ggaag.com/verity/art/v2/"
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
            Layer("cover-180.webp", 3568, "1d78232bed89ed2bdbb953a5ed504c9274eddf7367e6bfe2a92ca75732be80a7"),
            Layer("cover-480.webp", 16672, "56c5db4f0485554e66d261f7dca5c7cb05c92aa93dc4155f882500ea87ce91df"),
            Layer("cover-1080.webp", 73264, "9730217258dc7a226b1735174eb576164fd020e1edc096f0020d04030a473ed1")
        ),
        listOf(
            Layer("cabin-180.webp", 4636, "04e3e99d36af81a08bf6be3675ba86bad5cd8cc6281d03cca6e433664ab4251e"),
            Layer("cabin-480.webp", 24390, "73864b9427ef4473c37b3228990764fb300bd2e3dcb9bfb85de8d68d5610b9e8"),
            Layer("cabin-1080.webp", 114276, "99837d44aa21dfa3f3af96b4f403f57ca3851670ff02ffc92b9b7981825406ac")
        )
    )

    // A page observes one stable process-owned request. Leaving a tab never cancels it.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    data class Scene(val level: Int = -1, val image: ImageBitmap? = null,
                     val localReady: Boolean = false, val loading: Boolean = false)
    private val state = List(scenes.size) { MutableStateFlow(Scene()) }
    private val wantNetwork = BooleanArray(scenes.size)
    private val jobs = arrayOfNulls<Job>(scenes.size)
    fun scene(index: Int) = state[index]

    // Both launcher and game run in the same process. Keep verified disk files only while playing.
    val playing = androidx.compose.runtime.mutableStateOf(false)
    fun releaseForGame() {
        playing.value = true
        for (i in jobs.indices) {
            jobs[i]?.cancel()
            jobs[i] = null
            wantNetwork[i] = false
            state[i].value = Scene()
        }
    }

    fun returnToLauncher() { playing.value = false }

    fun request(context: android.content.Context, index: Int, online: Boolean) {
        if (playing.value) return
        val app = context.applicationContext
        if (online) wantNetwork[index]=true
        val result = state[index]
        val layers = scenes[index]
        if (result.value.level == layers.lastIndex || jobs[index]?.isActive==true) return
        if (!online && result.value.localReady) return
        jobs[index] = scope.launch {
            val dir = File(app.noBackupFilesDir,"verity-art-v1")
            val old = File(app.cacheDir,"verity-art-v1")
            result.value = result.value.copy(loading=true)
            suspend fun read(level: Int, network: Boolean): Boolean {
                val layer = layers[level]
                val image = withContext(Dispatchers.IO) {
                    try {
                        if (!network) {
                            val previous = File(old,layer.sha)
                            val dest = File(dir,layer.sha)
                            if (!dest.exists() && previous.isFile) {
                                dir.mkdirs()
                                previous.renameTo(dest)
                            }
                        }
                        layer.read(dir,network)
                    } catch (_: IOException) { null }
                      catch (_: SecurityException) { null }
                } ?: return false
                if (level>result.value.level) result.value=result.value.copy(level=level,image=image)
                return true
            }
            try {
                for (level in layers.lastIndex downTo result.value.level+1) if (read(level,false)) break
                result.value=result.value.copy(localReady=true)
                if (wantNetwork[index]) for (pause in listOf(0L,2500L,12000L,45000L)) {
                    if (result.value.level==layers.lastIndex) break
                    delay(pause)
                    for (level in result.value.level+1..layers.lastIndex) read(level,true)
                }
            } finally {
                if (isActive) {
                    wantNetwork[index]=false
                    result.value=result.value.copy(localReady=true,loading=false)
                }
            }
        }
    }
}
