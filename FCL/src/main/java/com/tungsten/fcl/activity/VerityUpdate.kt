package com.tungsten.fcl.activity

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.tungsten.fcl.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.util.concurrent.CancellationException
import javax.net.ssl.HttpsURLConnection

private const val ORIGIN = "https://dl.ggaag.com/verity"
private const val MAX_MANIFEST = 16384

internal data class VerityRelease(val code: Int, val version: String, val item: ResourcePool.Item) {
    val sizeMB get() = (item.bytes() + 999_999) / 1_000_000

    companion object {
        fun parse(data: String): VerityRelease? {
            val json = JSONObject(data)
            require(json.getString("packageName") == BuildConfig.APPLICATION_ID)
            require(json.getString("abi") == "arm64-v8a")
            val code = json.getLong("versionCode")
            require(code in 1..Int.MAX_VALUE.toLong())
            if (code <= BuildConfig.VERSION_CODE) return null

            val version = json.getString("versionName")
            val size = json.getLong("size")
            val hash = json.getString("sha256")
            require(version.matches(Regex("""[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}""")))
            require(hash.matches(Regex("[a-f0-9]{64}")) && size in 1..300_000_000L)
            val filename = "Verity-$version.apk"
            val url = "$ORIGIN/releases/$version/$filename"
            require(json.getString("url") == url)
            return VerityRelease(code.toInt(), version, ResourcePool.Item(filename, size, url, hash))
        }
    }
}

internal object VerityUpdate {
    fun latest(): VerityRelease? {
        val connection = URL("$ORIGIN/latest.json").openConnection() as HttpsURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.setRequestProperty("Accept-Encoding", "identity")
            check(connection.responseCode == 200)
            check(connection.contentLengthLong <= MAX_MANIFEST)
            val buffer = ByteArray(MAX_MANIFEST + 1)
            var length = 0
            connection.inputStream.use { input ->
                while (length < buffer.size) {
                    val n = input.read(buffer, length, buffer.size - length)
                    if (n < 0) break
                    length += n
                }
            }
            check(length in 1..MAX_MANIFEST)
            VerityRelease.parse(String(buffer, 0, length, Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    fun wifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun dir(context: Context) = File(context.cacheDir, "verity-updates")
    fun apk(context: Context, release: VerityRelease) = File(dir(context), release.item.name())

    // Restrict cleanup to APKs owned by this updater, never game files or other caches.
    fun clean(context: Context, keep: VerityRelease?) {
        val name = keep?.item?.name()
        dir(context).listFiles()?.forEach {
            if (it.isFile && it.name.startsWith("Verity-") &&
                (it.name.endsWith(".apk") || it.name.endsWith(".apk.part")) &&
                it.name != name && it.name != "$name.part") it.delete()
        }
    }

    fun prepare(context: Context, release: VerityRelease, wifiOnly: Boolean, progress: (Int) -> Unit) {
        val file = apk(context, release)
        if (wifiOnly && !wifi(context)) {
            if (!file.exists()) throw CancellationException()
            verify(context, release)
            return
        }
        ResourcePool.downloadApk(dir(context), release.item) { text ->
            if (wifiOnly && !wifi(context)) throw CancellationException()
            progress(text.substringBefore('%').toInt())
        }
        verify(context, release)
    }

    @Suppress("DEPRECATION")
    fun verify(context: Context, release: VerityRelease) {
        val file = apk(context, release)
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate = pm.getPackageArchiveInfo(file.path, flags)
        val signer = installed.signingInfo?.apkContentsSigners?.singleOrNull()
        if (candidate == null || candidate.packageName != installed.packageName ||
            candidate.longVersionCode != release.code.toLong() ||
            candidate.longVersionCode <= installed.longVersionCode ||
            candidate.versionName != release.version || signer == null ||
            candidate.signingInfo?.apkContentsSigners?.singleOrNull() != signer ||
            !ResourcePool.valid(file, release.item)) {
            file.delete()
            throw InvalidApk()
        }
    }

    class InvalidApk : Exception()
}
