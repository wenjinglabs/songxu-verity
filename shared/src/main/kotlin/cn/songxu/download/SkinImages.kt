package cn.songxu.download

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Only locally generated names appear in launcher-appearance. Never retain the source URI.
object SkinImages {
    private val names = Regex("skin-[a-f0-9]{32}\\.jpg")
    private val cache = LruCache<String,ImageBitmap>(2)
    fun valid(name: String?) = name?.takeIf { names.matches(it) }.orEmpty()
    fun importPhoto(context: Context, uri: Uri, portrait: Boolean): String {
        require(uri.scheme == "content")
        val max = if (portrait) 256 else 1024
        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            require(w in 1..32768 && h in 1..32768 && w.toLong()*h <= 100_000_000L)
            val longest = maxOf(w,h)
            if (longest > max) decoder.setTargetSize(maxOf(1,w*max/longest),maxOf(1,h*max/longest))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val file = File(context.noBackupFilesDir,"skin-" + UUID.randomUUID().toString().replace("-","") + ".jpg")
        try {
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG,88,it)) }
            cache.put(file.name,image.asImageBitmap())
            return file.name
        } catch (e:Exception) {
            file.delete()
            throw e
        }
    }
    internal fun discardOld(root:File, old:Appearance, next:Appearance) {
        for (name in listOf(old.avatarFile,old.bannerFile)) {
            if (valid(name).isEmpty() || name==next.avatarFile || name==next.bannerFile) continue
            cache.remove(name)
            File(root,name).delete()
        }
    }
    internal fun cached(name:String):ImageBitmap? = cache[name]
    internal fun read(context:Context,name:String):ImageBitmap? {
        if(valid(name).isEmpty()) return null
        val target=File(context.noBackupFilesDir,name)
        return cached(name) ?: BitmapFactory.decodeFile(target.path)?.asImageBitmap()?.also {cache.put(name,it)}
    }
}

@Composable
fun rememberSkinImage(name:String):ImageBitmap? {
    val ctx=LocalContext.current.applicationContext
    return key(name) {
        val image by produceState(SkinImages.cached(name),name) {
            if (name.isNotEmpty() && value==null) value=withContext(Dispatchers.IO){ SkinImages.read(ctx,name) }
        }
        image
    }
}
