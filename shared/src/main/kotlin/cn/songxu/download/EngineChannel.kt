package cn.songxu.download

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import java.io.*
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** The shell keeps its pinned recovery engine. Only a verified, compatible revision can supersede it. */
object EngineChannel {
    private const val KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEnJpUloEOWhgelrpXF6Gow1qUT3k/hNhoupWvl0YJw1vcB8L5SIIjW+Nxr1K9tiV6bgEwyQOm4amSESS3MvdvYw=="
    const val UPDATE_API = "https://47.95.2.53:31127/verity"
    private const val FILES = "https://dl.ggaag.com/verity"
    private const val LIMIT = 65536
    private const val IDLE = "连接 Wi-Fi 后自动准备组件更新，下次重新打开应用时生效。"
    val status = MutableStateFlow(IDLE)
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var work: Job? = null
    private val hex = Regex("[a-f0-9]{64}")
    private val versionPattern = Regex("""[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}""")
    private data class Block(val length: Int,val digest: String,val offset: Long)
    private data class Library(val name: String,val size: Long,val digest: String)
    private data class Release(val version: String,val code: Long,val base: String,val size: Long,
        val digest: String,val blocks: List<Block>,val libs: List<Library>)

    fun supported(ctx: Context) = Build.VERSION.SDK_INT>=30 &&
        ctx.applicationInfo.appComponentFactory=="cn.songxu.start.EngineFactory"

    private fun root(noBackup: File, shell: String) = File(noBackup,"channel-v1/$shell")
    private fun shell(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName,0)

    @JvmStatic fun directory(ctx: Context, version: String): File {
        val host=checkNotNull(shell(ctx).versionName)
        return if (version==host) File(ctx.noBackupFilesDir,"engine/$version")
            else File(root(ctx.noBackupFilesDir,host),version)
    }

    private fun parse(raw: ByteArray, host: String): Release {
        require(raw.size in 1..LIMIT)
        val envelope=JSONObject(String(raw,Charsets.UTF_8))
        val body=Base64.decode(envelope.getString("body"),Base64.NO_WRAP)
        val verifier=Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.decode(KEY,Base64.NO_WRAP))))
        verifier.update(body)
        check(verifier.verify(Base64.decode(envelope.getString("signature"),Base64.NO_WRAP)))
        val json=JSONObject(String(body,Charsets.UTF_8))
        require(json.getInt("format")==1 && json.getString("shell")==host &&
            json.getString("package")=="cn.songxu.verity.debug" && json.getString("abi")=="arm64-v8a")
        val version=json.getString("version")
        val code=json.getLong("code")
        val base=json.getString("base")
        val size=json.getLong("size")
        val digest=json.getString("digest")
        require(version.matches(versionPattern) && code in 1L..2147483647L && size in 1L..134217728L &&
            base.matches(hex) && digest.matches(hex))
        val parts=json.getJSONArray("blocks")
        require(parts.length() in 1..512)
        val blocks=List(parts.length()) { i ->
            val b=parts.getJSONArray(i)
            Block(b.getInt(0),b.getString(1),b.getLong(2)).also {
                require(it.length in 1..524288 && it.digest.matches(hex) && it.offset in -1L..134217728L)
            }
        }
        require(blocks.sumOf { it.length.toLong() }==size)
        val rows=json.getJSONArray("libs")
        require(rows.length() in 1..200)
        val libs=List(rows.length()) { i ->
            val l=rows.getJSONArray(i)
            Library(l.getString(0),l.getLong(1),l.getString(2)).also {
                require(it.name.matches(Regex("""lib[A-Za-z0-9_.+-]+[.]so""")) &&
                    it.size in 1L..134217728L && it.digest.matches(hex))
            }
        }
        require(libs.map { it.name }.distinct().size==libs.size && libs.sumOf { it.size }<=400000000L)
        return Release(version,code,base,size,digest,blocks,libs)
    }

    private fun checked(file: File, size: Long, digest: String) = !file.canWrite() &&
        !Files.isSymbolicLink(file.toPath()) && ParallelFile.valid(file,size,digest)

    private fun verify(slot: File,r: Release) {
        val lib=File(slot,"lib")
        require(!Files.isSymbolicLink(slot.toPath()) && !Files.isSymbolicLink(lib.toPath()))
        check(checked(File(slot,"engine.apk"),r.size,r.digest))
        check(lib.list()?.size==r.libs.size)
        for (entry in r.libs) check(checked(File(lib,entry.name),entry.size,entry.digest))
    }

    private fun save(file: File, bytes: ByteArray) {
        val tmp=File.createTempFile("commit-",null,file.parentFile)
        try {
            FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
            Files.move(tmp.toPath(),file.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    private fun read(file: File,host: String): Release? = try {
        if (file.length() in 1L..LIMIT.toLong()) parse(file.readBytes(),host) else null
    } catch (_: Exception) { null }

    // Only the main process may promote. Helper processes follow the same active revision.
    @JvmStatic fun select(noBackup: File, host: String, base: String, main: Boolean): File? {
        val dir=root(noBackup,host)
        if (!dir.isDirectory) return null
        val active=File(dir,"active")
        val trial=File(dir,"trial")
        val pending=File(dir,"pending")
        val reject=File(dir,"rejected")
        return try {
            if (main && trial.isFile) {
                // A prior attempt never reached the home screen. Stay on the confirmed revision.
                save(reject,trial.readBytes())
                trial.delete()
            }
            if (main && pending.isFile) {
                val next=read(pending,host)
                val floor=maxOf(read(active,host)?.code ?: 0,read(reject,host)?.code ?: 0)
                if (next!=null && next.base==base && next.code>floor && next.version!=host) {
                    Files.move(pending.toPath(),trial.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                } else pending.delete()
            }
            listOf(trial,active).firstNotNullOfOrNull { pointer ->
                val r=read(pointer,host) ?: return@firstNotNullOfOrNull null
                if (r.base!=base || r.version==host) return@firstNotNullOfOrNull null
                try { File(dir,r.version).also { verify(it,r) } }
                catch (_: Exception) {
                    if (main) {
                        save(reject,pointer.readBytes())
                        pointer.delete()
                    }
                    null
                }
            }
        } catch (_: Exception) { null }
    }

    fun onHome(ctx: Context, version: String, code: Int) {
        if (!supported(ctx)) return
        val app=ctx.applicationContext
        scope.launch {
            try {
                val host=checkNotNull(shell(app).versionName)
                val dir=root(app.noBackupFilesDir,host)
                val trial=File(dir,"trial")
                val current=read(trial,host)
                if (current?.version==version && current.code==code.toLong()) {
                    Files.move(trial.toPath(),File(dir,"active").toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                }
                refresh(app,version,code)
            } catch (_: Exception) { status.value="本次继续使用已安装的组件。" }
        }
    }

    private fun wifi(ctx: Context): Boolean {
        val manager=ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val net=manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            net.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            net.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun fetch(ctx: Context,url: String,limit: Int): ByteArray {
        check(wifi(ctx))
        val connection=URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.useCaches=false
            connection.setRequestProperty("Accept-Encoding","identity")
            connection.connectTimeout=6000
            connection.readTimeout=10000
            check(connection.responseCode==200 && connection.contentLengthLong<=limit)
            val bytes=ByteArrayOutputStream()
            val buffer=ByteArray(32768)
            connection.inputStream.use { input ->
                while (true) {
                    val n=input.read(buffer)
                    if (n<0) break
                    check(bytes.size()+n<=limit && wifi(ctx))
                    bytes.write(buffer,0,n)
                }
            }
            return bytes.toByteArray()
        } finally { connection.disconnect() }
    }

    private fun valid(bytes: ByteArray,block: Block): Boolean {
        if (bytes.size!=block.length) return false
        val hash=MessageDigest.getInstance("SHA-256").digest(bytes)
        return hash.indices.all { (hash[it].toInt() and 255)==block.digest.substring(2*it,2*it+2).toInt(16) }
    }

    @Synchronized fun refresh(ctx: Context,version: String,code: Int) {
        if (!supported(ctx) || work?.isActive==true) return
        val app=ctx.applicationContext
        work=scope.launch {
            try {
                val pkg=shell(app)
                val host=checkNotNull(pkg.versionName)
                val dir=root(app.noBackupFilesDir,host)
                val pending=File(dir,"pending")
                if (read(pending,host)!=null) {
                    status.value="组件已准备好，下次重新启动应用时生效。"
                    return@launch
                }
                if (!wifi(app)) { status.value=IDLE; return@launch }
                status.value="正在检查组件…"
                val raw=fetch(app,"$UPDATE_API/channel/v1/$host.json",LIMIT)
                val next=parse(raw,host)
                if (next.code<=maxOf(code.toLong(),pkg.longVersionCode) || next.version==version || next.version==host) {
                    status.value="组件已是最新版本。"
                    return@launch
                }
                if (next.code<=(read(File(dir,"rejected"),host)?.code ?: 0)) {
                    status.value="新组件暂不可用，已保留原版本。"
                    return@launch
                }
                val base=File(app.noBackupFilesDir,"engine/$host/engine.apk")
                check(checked(base,base.length(),next.base))
                val slot=File(dir,next.version)
                check(slot.mkdirs() || slot.isDirectory)
                check(!Files.isSymbolicLink(slot.toPath()) && slot.usableSpace>next.size*2+next.libs.sumOf { it.size })
                status.value="正在准备新版组件，不影响当前游戏。"
                stage(app,base,slot,next)
                verify(slot,next)
                save(pending,raw)
                status.value="组件已准备好，下次重新启动应用时生效。"
            } catch (_: Exception) { status.value="暂时无法更新组件，可继续使用当前版本。" }
        }
    }

    private suspend fun stage(ctx: Context,base: File,slot: File,r: Release) {
        val cache=File(slot,"parts").apply { mkdirs() }
        val missing=r.blocks.filter { it.offset<0 }.distinctBy { it.digest }
        coroutineScope {
            val index=java.util.concurrent.atomic.AtomicInteger()
            repeat(minOf(3,missing.size)) {
                launch {
                    while (true) {
                        ensureActive()
                        val b=missing.getOrNull(index.getAndIncrement()) ?: break
                        val path=File(cache,b.digest)
                        if (ParallelFile.valid(path,b.length.toLong(),b.digest)) continue
                        val bytes=fetch(ctx,"$FILES/parts/v1/"+b.digest+".bin",b.length)
                        check(valid(bytes,b))
                        save(path,bytes)
                    }
                }
            }
        }
        val apk=File(slot,"engine.apk")
        val tmp=File.createTempFile("build-",null,slot)
        try {
            FileOutputStream(tmp).use { out ->
                check(tmp.setReadOnly())
                RandomAccessFile(base,"r").use { source ->
                    for (b in r.blocks) {
                        val data=if (b.offset>=0) {
                            source.seek(b.offset)
                            ByteArray(b.length).also { source.readFully(it) }
                        } else File(cache,b.digest).readBytes()
                        check(valid(data,b))
                        out.write(data)
                    }
                }
                out.fd.sync()
            }
            check(checked(tmp,r.size,r.digest))
            Files.move(tmp.toPath(),apk.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { tmp.delete() }
        val pm=ctx.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val own=pm.getPackageInfo(ctx.packageName,flags)
        val info=checkNotNull(pm.getPackageArchiveInfo(apk.path,flags))
        val signer=checkNotNull(own.signingInfo?.apkContentsSigners?.singleOrNull())
        check(info.packageName==own.packageName && info.versionName==r.version &&
            info.longVersionCode==r.code && info.signingInfo?.apkContentsSigners?.singleOrNull()==signer)
        val libs=File(slot,"lib").apply { mkdirs() }
        check(!Files.isSymbolicLink(libs.toPath()))
        ZipFile(apk).use { zip ->
            for (lib in r.libs) {
                val item=checkNotNull(zip.getEntry("lib/arm64-v8a/"+lib.name))
                check(item.size==lib.size)
                val dest=File(libs,lib.name)
                val tmpLib=File.createTempFile("native-",null,slot)
                try {
                    FileOutputStream(tmpLib).use { out ->
                        check(tmpLib.setReadOnly())
                        zip.getInputStream(item).use { it.copyTo(out,131072) }
                    }
                    Files.move(tmpLib.toPath(),dest.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                } finally { tmpLib.delete() }
            }
        }
        missing.forEach { File(cache,it.digest).delete() }
        cache.delete()
    }
}
