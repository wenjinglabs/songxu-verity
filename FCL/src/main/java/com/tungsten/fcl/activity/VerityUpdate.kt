package com.tungsten.fcl.activity

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.tungsten.fcl.BuildConfig
import org.json.JSONObject
import cn.songxu.download.BinaryDelta
import cn.songxu.download.ParallelFile
import java.io.IOException
import java.io.File
import java.net.URL
import java.util.concurrent.CancellationException
import javax.net.ssl.HttpsURLConnection

private const val ORIGIN = "https://dl.ggaag.com/verity"
private const val MAX_MANIFEST = 16384

internal data class AppPatch(val fromHash: String, val fromBytes: Long, val item: ResourcePool.Item)

internal data class VerityRelease(val code: Int, val version: String, val item: ResourcePool.Item,
                                  val patch: AppPatch? = null, val required: Boolean = false) {
    val sizeMB get() = (item.bytes() + 999_999) / 1_000_000

    companion object {
        fun parse(data: String, shellCode: Long = BuildConfig.VERSION_CODE.toLong(), shellName: String = BuildConfig.VERSION_NAME): VerityRelease? {
            val json = JSONObject(data)
            require(json.getString("packageName") == BuildConfig.APPLICATION_ID)
            require(json.getString("abi") == "arm64-v8a")
            val code = json.getLong("versionCode")
            require(code in 1..Int.MAX_VALUE.toLong())
            if (code <= shellCode) return null

            val version = json.getString("versionName")
            val size = json.getLong("size")
            val hash = json.getString("sha256")
            require(version.matches(Regex("""[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}""")))
            require(hash.matches(Regex("[a-f0-9]{64}")) && size in 1..300_000_000L)
            val filename = "Verity-$version.apk"
            val url = "$ORIGIN/releases/$version/$filename"
            require(json.getString("url") == url)
            // Older manifests and unsupported bases continue to use the full signed installer.
            val delta = json.optJSONObject("starterDeltas")?.optJSONObject(shellName)
            val patch = delta?.let {
                val bytes = it.optLong("size",0)
                val digest = it.optString("sha256")
                val from = it.optString("baseSha256")
                val length = it.optLong("baseSize",0)
                val hex = Regex("[a-f0-9]{64}")
                if (bytes !in 1 until size || length !in 1..300_000_000L ||
                    !digest.matches(hex) || !from.matches(hex)) return@let null
                val name = "Verity-$digest.vdp"
                AppPatch(from,length,ResourcePool.Item(name,bytes,"$ORIGIN/releases/$version/$name",digest))
            }
            return VerityRelease(code.toInt(), version, ResourcePool.Item(filename, size, url, hash), patch, json.opt("forceUpdate") == true)
        }
    }
}

internal object VerityUpdate {
    // Compare against the installed APK, never the independently updated engine.
    fun cachedRequirement(context: Context): VerityRelease? = runCatching {
        val raw = context.getSharedPreferences("verity_updates", 0).getString("requiredRelease", null)
            ?: return null
        val pkg = context.packageManager.getPackageInfo(context.packageName,0)
        VerityRelease.parse(raw, pkg.longVersionCode, pkg.versionName.orEmpty())?.takeIf { it.required }
    }.getOrNull()

    fun latest(context: Context): VerityRelease? {
        val shell=context.packageManager.getPackageInfo(context.packageName,0)
        val connection = URL("${cn.songxu.download.EngineChannel.UPDATE_API}/latest.json").openConnection() as HttpsURLConnection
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
            val body=String(buffer, 0, length, Charsets.UTF_8)
            val release=VerityRelease.parse(body,shell.longVersionCode,shell.versionName.orEmpty())
            Premium.read(context,JSONObject(body))
            context.getSharedPreferences("verity_updates", 0).edit()
                .putString("requiredRelease", if (release?.required == true) body else null).apply()
            release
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
        val delta = keep?.patch?.item?.name()
        dir(context).listFiles()?.forEach {
            if (it.isFile && it.name.startsWith("Verity-") &&
                (it.name.endsWith(".apk") || it.name.endsWith(".apk.part") ||
                 it.name.endsWith(".vdp") || it.name.endsWith(".vdp.part")) &&
                it.name != name && it.name != "$name.part" && it.name != delta && it.name != "$delta.part") it.delete()
        }
    }

    @Synchronized
    fun prepare(context: Context, release: VerityRelease, wifiOnly: Boolean, progress: (String,Int) -> Unit) {
        val file = apk(context, release)
        if (ResourcePool.valid(file, release.item)) {
            verify(context,release)
            return
        }
        fun checkNetwork() {
            if (Thread.currentThread().isInterrupted || (wifiOnly && !wifi(context))) throw CancellationException()
        }
        fun fetch(item: ResourcePool.Item, label: String) {
            checkNetwork()
            progress(label,0)
            ResourcePool.downloadApk(dir(context),item) { text ->
                checkNetwork()
                progress(label,text.substringBefore('%').toInt())
            }
        }
        val base = File(context.applicationInfo.sourceDir)
        val delta = release.patch
        if (delta != null && ParallelFile.valid(base,delta.fromBytes,delta.fromHash)) {
            val patch = File(dir(context),delta.item.name())
            try {
                fetch(delta.item,"下载变化的部分")
                var written = 0L
                BinaryDelta.apply(base,patch,file,release.item.bytes(),release.item.hash(),true) { count ->
                    written += count
                    progress("合并安装包",(100*written/release.item.bytes()).toInt())
                }
                patch.delete()
                verify(context,release)
                return
            } catch (e: IOException) {
                if (Thread.currentThread().isInterrupted || e.message?.contains("ENOSPC")==true) throw e
                patch.delete()
                // Fall back to the normal update path. Do not relax the Wi-Fi or signing checks.
            }
        }
        fetch(release.item,"下载更新")
        verify(context,release)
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
