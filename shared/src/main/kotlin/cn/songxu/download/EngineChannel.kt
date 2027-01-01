package cn.songxu.download

import android.net.Network
import android.os.SystemClock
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
    internal const val FILES = "https://dl.ggaag.com/verity"
    private const val LIMIT = 65536
    data class State(val message: String, val ready: String? = null, val progress: Float? = null,
                     val offer: ComponentOffer? = null, val mustWait: Boolean = false)
    val status = MutableStateFlow(State("正在读取组件状态…"))
    val applied = MutableStateFlow<String?>(null)
    private var lastCheck = 0L
    private var retryRequested = false
    private var queuedApproval: ComponentOffer? = null
    private var watching = false
    @Volatile private var initialized = false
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

    internal fun signedBody(raw: ByteArray): JSONObject {
        require(raw.size in 1..LIMIT)
        val envelope=JSONObject(String(raw,Charsets.UTF_8))
        val body=Base64.decode(envelope.getString("body"),Base64.NO_WRAP)
        val verifier=Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.decode(KEY,Base64.NO_WRAP))))
        verifier.update(body)
        check(verifier.verify(Base64.decode(envelope.getString("signature"),Base64.NO_WRAP)))
        return JSONObject(String(body,Charsets.UTF_8))
    }

    private fun parse(raw: ByteArray, host: String): Release {
        val json=signedBody(raw)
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

    internal fun save(file: File, bytes: ByteArray) {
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
        val retried=File(dir,"retried")
        fun rejectRelease(pointer: File, reason: String) {
            val failed = read(pointer,host)
            if (failed != null && failed.code >= (read(reject,host)?.code ?: 0L)) {
                save(reject,pointer.readBytes())
                save(File(dir,"reason"),reason.toByteArray())
            }
            pointer.delete()
        }
        return try {
            if (main && trial.isFile) {
                // A process can be reclaimed or closed before home. Give a verified
                // revision one more start, never an unbounded loop after a crash.
                val previous=read(trial,host)
                if (previous==null || previous.base!=base) trial.delete()
                else if (read(retried,host)?.digest==previous.digest)
                    rejectRelease(trial,"startup")
                else save(retried,trial.readBytes())
            }
            if (main && pending.isFile) {
                val next=read(pending,host)
                val floor=maxOf(read(active,host)?.code ?: 0L,read(reject,host)?.code ?: 0L,
                    read(trial,host)?.code ?: 0L)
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
                        rejectRelease(pointer,"integrity")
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
                    File(dir,"retried").delete()
                    applied.value=version
                }
            } catch (_: Exception) {
                status.value=State("组件启动确认失败，请检查可用空间后重新打开应用。")
                return@launch
            }
            initialized=true
            watchNetwork(app,version,code)
            refresh(app,version,code,force=false)
        }
    }

    @Synchronized private fun watchNetwork(app: Context, version: String, code: Int) {
        if (watching) return
        val cm=app.getSystemService(ConnectivityManager::class.java) ?: return
        // One callback for the main process, with no Activity reference.
        val callback=object : ConnectivityManager.NetworkCallback() {
            private var available=wifi(app)
            override fun onLost(network: Network) { available=false }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val now=eligible(caps)
                val restored=now && !available
                available=now
                if (restored) refresh(app,version,code)
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
            watching=true
        } catch (_: RuntimeException) { /* onResume also rechecks */ }
    }

    internal fun wifi(ctx: Context): Boolean {
        val manager=ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val net=manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return eligible(net)
    }

    private fun eligible(net: NetworkCapabilities) =
        net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            net.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            net.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)


    private class WifiLost : IOException("network changed")

    internal fun fetch(ctx: Context,url: String,limit: Int, wifiOnly: Boolean, quick: Boolean=false): ByteArray {
        if (wifiOnly && !wifi(ctx)) throw WifiLost()
        val connection=URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.useCaches=false
            connection.setRequestProperty("Accept-Encoding","identity")
            connection.connectTimeout=if (quick) 2200 else 6000
            connection.readTimeout=if (quick) 2200 else 10000
            if (connection.responseCode!=200) throw IOException("HTTP "+connection.responseCode)
            check(connection.contentLengthLong<=limit)
            val bytes=ByteArrayOutputStream()
            val buffer=ByteArray(32768)
            connection.inputStream.use { input ->
                while (true) {
                    val n=input.read(buffer)
                    if (n<0) break
                    check(bytes.size()+n<=limit)
                    if (wifiOnly && !wifi(ctx)) throw WifiLost()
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

    @Synchronized fun refresh(ctx: Context, version: String, code: Int, force: Boolean = true,
                              approved: ComponentOffer? = null) {
        if (!supported(ctx)) return
        if (!initialized) {
            if (force) status.value=State("正在准备组件，完成后会自动检查。")
            return
        }
        if (approved!=null && status.value.offer!=approved) return
        if (work?.isActive==true) {
            if (force) retryRequested=true
            if (approved!=null) queuedApproval=approved
            return
        }
        if (!force && lastCheck!=0L && SystemClock.elapsedRealtime()-lastCheck<60_000L) return
        val app=ctx.applicationContext
        work=scope.launch {
            try {
                checkChannel(app,version,code,approved)
            } finally {
                synchronized(this@EngineChannel) {
                    work=null
                    if (retryRequested) {
                        retryRequested=false
                        val approval=queuedApproval
                        queuedApproval=null
                        refresh(app,version,code,approved=approval)
                    }
                }
            }
        }
    }

    private suspend fun retrieve(app: Context,url: String,limit: Int,wifiOnly: Boolean): ByteArray {
        repeat(3) { attempt ->
            try { return fetch(app,url,limit,wifiOnly) }
            catch (e: IOException) {
                if (wifiOnly && !wifi(app)) throw WifiLost()
                if (e is WifiLost || attempt==2) throw e
                delay(700L shl attempt)
            }
        }
        error("unreachable")
    }

    // The starter may stage but must never consume a trial or change the active engine.
    private val launchLock=kotlinx.coroutines.sync.Mutex()
    suspend fun beforeLaunch(ctx: Context, baseDigest: String, approved: ComponentOffer?): State {
        launchLock.lock()
        try {
            val app=ctx.applicationContext
            val pkg=shell(app)
            val host=checkNotNull(pkg.versionName)
            val manager=app.getSystemService(android.app.ActivityManager::class.java)
            if (manager?.runningAppProcesses?.any { it.uid==app.applicationInfo.uid &&
                    it.processName==app.packageName }==true) return State("返回启动器")
            val dir=root(app.noBackupFilesDir,host)
            val local=listOf("active","trial").mapNotNull { read(File(dir,it),host) }
                .filter { it.base==baseDigest }.maxByOrNull { it.code }
            checkChannel(app,local?.version ?: host,local?.code?.toInt() ?: pkg.longVersionCode.toInt(),
                approved,baseDigest)
            return status.value
        } finally { launchLock.unlock() }
    }

    private suspend fun checkChannel(app: Context,version: String,code: Int,approved: ComponentOffer?,
                                     startupBase: String?=null) {
        var mandatory=false
        var candidate: (() -> ComponentOffer)?=null
        var ready: String?=null
        var reason="组件清单验证失败，继续使用 $version。"
        var phase="查询组件版本"
        fun report(message: String) {
            val target=ready
            status.value=if (mandatory || target==null) State(message,mustWait=mandatory)
                else State("组件 $target 已就绪，重启后生效。"+message,target)
        }
        try {
            val pkg=shell(app)
            val host=checkNotNull(pkg.versionName)
            val dir=root(app.noBackupFilesDir,host)
            val pending=File(dir,"pending")
            val base=File(app.noBackupFilesDir,"engine/$host/engine.apk")
            val running=maxOf(code.toLong(),pkg.longVersionCode)
            val rejected=read(File(dir,"rejected"),host)
            if(rejected!=null && Support.enabled() && rejected.code>running) {
                val flag=File(dir,"reported-"+rejected.code)
                if(flag.createNewFile()){
                    val cause=if(runCatching {File(dir,"reason").readText()}.getOrNull()=="startup") "startup" else "integrity"
                    Support.event("rollback",cause,extra=JSONObject().put("target",rejected.version))
                }
            }
            val floor=maxOf(running,rejected?.code ?: 0L)
            // Keep a verified candidate through network failures, but do not let
            // it hide a newer release when several updates arrive before restart.
            val saved=read(pending,host)?.takeIf { r ->
                r.code>floor && r.version!=host && r.version!=version &&
                    runCatching { verify(File(dir,r.version),r) }.isSuccess
            }
            if (saved!=null) ready=saved.version else pending.delete()
            // A small signed manifest can be checked on any network. Payloads are gated below.
            report(if (ready==null) "正在检查组件…" else "")
            val url="$UPDATE_API/channel/v1/$host.json"
            val raw=if (startupBase==null) retrieve(app,url,LIMIT,false) else fetch(app,url,LIMIT,false,quick=true)
            val next=parse(raw,host)
            if (saved!=null && saved.code>=next.code) { report(""); return }
            if (next.code<=running || next.version==version || next.version==host) {
                report(if (next.code==running && next.version==version) "组件 $version 已是最新版本。"
                       else "当前组件 $version，暂无更高版本。")
                return
            }
            if (next.code<=floor) {
                val startup=File(dir,"reason").let { it.isFile && it.readText()=="startup" }
                val failure=if (startup) "连续两次启动未完成" else "文件校验失败"
                report("组件 ${rejected?.version} $failure，已恢复 $version。可继续使用，下个版本发布后会自动检查。")
                return
            }
            if (startupBase!=null) {
                require(next.base==startupBase)
                mandatory=true
            }
            val slot=File(dir,next.version)
            phase="准备组件更新"
            reason="无法准备新版组件，请重试。"
            val cache=File(slot,"parts")
            check(!Files.isSymbolicLink(slot.toPath()) && !Files.isSymbolicLink(cache.toPath()))
            val missing=next.blocks.filter { it.offset<0 }.distinctBy { it.digest }
            fun remaining()=missing.sumOf { block ->
                val file=File(cache,block.digest)
                if (!Files.isSymbolicLink(file.toPath()) && ParallelFile.valid(file,block.length.toLong(),block.digest))
                    0L else block.length.toLong()
            }
            val offer=ComponentOffer(next.version,next.code,next.digest,remaining())
            if (!offer.canDownload(wifi(app),approved)) {
                if (!mandatory && ready!=null) report("")
                else status.value=State("组件 ${offer.version} 可用。连上不计流量的 Wi-Fi 后自动下载，也可以使用当前网络，可能消耗流量。",offer=offer,mustWait=mandatory)
                return
            }
            candidate={ offer.copy(bytes=remaining()) }
            reason="启动底包校验失败，请完整退出后再打开应用。"
            check(checked(base,base.length(),next.base))
            phase="创建组件目录"
            if (!slot.mkdirs() && !slot.isDirectory) throw IOException("directory")
            check(!Files.isSymbolicLink(slot.toPath()))
            // The recovery APK already exists. Reserve the assembly, libraries, missing
            // blocks and a small margin for the manifest and filesystem allocation.
            val required=offer.requiredSpace(next.size,next.libs.sumOf { it.size })
            if (slot.usableSpace<=required) {
                report("空间不足，请至少留出 ${(required+999999)/1000000} MB 再试。")
                return
            }
            phase="下载组件 ${next.version}"
            reason="组件 ${next.version} 校验失败，未启用。请重新检查更新。"
            stage(app,base,slot,next,missing,wifiOnly=approved!=offer) { message,progress ->
                phase=message
                status.value=State(message,progress=progress)
            }
            phase="验证组件 ${next.version}"
            status.value=State(phase)
            verify(slot,next)
            save(pending,raw)
            mandatory=false
            ready=next.version
            report("")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            Support.event("update_error",when {
                e is WifiLost -> "wifi"
                e.message?.contains("ENOSPC")==true -> "space"
                phase.contains("验证") || e !is IOException -> "verify"
                phase.contains("下载") -> "download"
                else -> "channel"
            },e)
            if ((mandatory || ready==null) && e is WifiLost && candidate!=null) {
                status.value=State("Wi-Fi 已断开，下载进度已保留。可等 Wi-Fi 恢复，或使用当前网络继续，可能消耗流量。",offer=candidate(),mustWait=mandatory)
                return
            }
            report(when {
                e is WifiLost -> ""
                e is IOException && phase=="查询组件版本" -> "暂时查不到新版本，当前组件仍可使用。"
                e is IOException -> if (e.message?.contains("ENOSPC")==true) "手机空间不足，请清理空间后重试。"
                    else "$phase 未完成，请检查网络或存储后重试。"
                else -> reason
            })
        } finally {
            synchronized(this@EngineChannel) { lastCheck=SystemClock.elapsedRealtime() }
        }
    }

    private suspend fun stage(ctx: Context,base: File,slot: File,r: Release,missing: List<Block>,wifiOnly: Boolean,
                              progress: (String,Float?) -> Unit) {
        val cache=File(slot,"parts").apply { mkdirs() }
        val total=missing.sumOf { it.length }
        var done=0
        progress("下载组件 ${r.version}",0f)
        coroutineScope {
            val index=java.util.concurrent.atomic.AtomicInteger()
            repeat(minOf(3,missing.size)) {
                launch {
                    while (true) {
                        ensureActive()
                        val b=missing.getOrNull(index.getAndIncrement()) ?: break
                        val path=File(cache,b.digest)
                        if (Files.isSymbolicLink(path.toPath()) || !ParallelFile.valid(path,b.length.toLong(),b.digest)) {
                            val bytes=retrieve(ctx,"$FILES/parts/v1/"+b.digest+".bin",b.length,wifiOnly)
                            check(valid(bytes,b))
                            save(path,bytes)
                        }
                        synchronized(index) {
                            done+=b.length
                            progress("下载组件 ${r.version} · ${done*100L/total}%",done.toFloat()/total)
                        }
                    }
                }
            }
        }
        progress("合并并校验组件 ${r.version}",null)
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
        progress("解压组件 ${r.version}",null)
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
