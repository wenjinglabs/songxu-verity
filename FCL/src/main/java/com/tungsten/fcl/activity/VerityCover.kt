package com.tungsten.fcl.activity

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.DataInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipFile

/** One still in the pinned 6.0.0 JAR. Never fetch a whole mod for the cover. */
internal object VerityCover {
    private const val ENTRY = "assets/verity/textures/intro/frame_0060.png"
    private const val OFFSET = 140521234L
    private const val COMPRESSED = 655932
    private const val SIZE = 655775
    private const val SHA256 = "af94bdfc4230a6a778b21a475867dff16119ba90939291349ecb0b3d042faaf8"

    private fun checked(bytes: ByteArray): ByteArray {
        require(bytes.size == SIZE)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        require(java.math.BigInteger(1, digest).toString(16).padStart(64, '0') == SHA256)
        return bytes
    }

    private fun fromMod(jar: File) = ZipFile(jar).use { zip ->
        val entry = requireNotNull(zip.getEntry(ENTRY))
        require(entry.size == SIZE.toLong())
        zip.getInputStream(entry).use { checked(ByteArray(SIZE).also(DataInputStream(it)::readFully)) }
    }

    private fun fromOrigin(): ByteArray {
        val mod = VerityMods.mainMod()
        val end = OFFSET + COMPRESSED - 1
        val connection = URL(mod.url()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4500
            connection.readTimeout = 6500
            connection.setRequestProperty("Range", "bytes=$OFFSET-$end")
            connection.setRequestProperty("Accept-Encoding", "identity")
            require(connection.responseCode == 206)
            require(connection.getHeaderField("Content-Range") == "bytes $OFFSET-$end/${mod.bytes()}")
            val compressed = ByteArray(COMPRESSED)
            connection.inputStream.use { DataInputStream(it).readFully(compressed) }
            val inflater = Inflater(true)
            try {
                return InflaterInputStream(compressed.inputStream(), inflater).use { raw ->
                    checked(ByteArray(SIZE).also(DataInputStream(raw)::readFully))
                }
            } finally { inflater.end() }
        } finally { connection.disconnect() }
    }

    @Synchronized
    fun load(cacheDir: File, mods: File): ImageBitmap? {
        val cache = File(cacheDir, "verity-cover-$SHA256.png")
        val jar = File(mods, VerityMods.mainMod().name())
        val bytes = runCatching {
            require(cache.length() == SIZE.toLong())
            checked(cache.readBytes())
        }.getOrNull() ?: (runCatching { fromMod(jar) }.getOrNull()
            ?: runCatching { fromOrigin() }.getOrNull())?.also {
                runCatching { cache.writeBytes(it) }
            } ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
    }
}
