package com.tungsten.fcl.activity

import android.content.Context
import android.os.SystemClock
import cn.songxu.download.EngineChannel
import cn.songxu.pages.PageProgram
import com.tungsten.fcl.BuildConfig
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface PageResult {
    data class Ready(val rows: List<List<String>>, val revision: Long=0): PageResult
    data class Confirm(val part: PagePart): PageResult
    data object Retry: PageResult
}

internal object PageChannel {
    private const val LIMIT=65536
    private val engine=BuildConfig.VERSION_NAME
    private val catalogLock=Mutex()
    private val locks=PlayPage.entries.associateWith { Mutex() }
    private var checkedAt=-1L
    private var online=false
    private var current: PageCatalog?=null
    private fun root(ctx: Context)=File(ctx.noBackupFilesDir,"pages-v1/$engine")

    private fun decode(raw: ByteArray): PageCatalog {
        val json=EngineChannel.signedBody(raw)
        require(json.getString("kind")=="songxu.pages" && json.getInt("format")==1 &&
            json.getString("package")==BuildConfig.APPLICATION_ID && json.getString("engine")==engine &&
            json.getLong("engineCode")==BuildConfig.VERSION_CODE.toLong())
        val pages=json.getJSONObject("pages")
        return PageCatalog(json.getLong("serial"),pages.keys().asSequence().associateWith { id ->
            require(PlayPage.valueOf(id)!=PlayPage.Progress)
            val p=pages.getJSONObject(id)
            PagePart(p.getLong("revision"),p.getInt("size"),p.getString("digest"))
        })
    }

    private fun read(file: File): PageCatalog? = try {
        if (file.length() in 1L..LIMIT.toLong()) decode(file.readBytes()) else null
    } catch (_: Exception) { null }

    // Serialized, coalesced metadata only. Never hold this lock during a DEX download.
    private suspend fun catalog(ctx: Context, force: Boolean): Pair<PageCatalog?,Boolean> = catalogLock.withLock {
        val file=File(root(ctx),"catalog")
        val local=read(file)
        if (local!=null && current?.accepts(local)!=false) current=local
        if (force || checkedAt<0 || SystemClock.elapsedRealtime()-checkedAt>=60_000) {
            online=false
            try {
                val raw=EngineChannel.fetch(ctx,"${EngineChannel.UPDATE_API}/pages/v1/$engine.json",LIMIT,false,true)
                val next=decode(raw)
                require(current?.accepts(next)!=false)
                if (next!=local) {
                    file.parentFile!!.mkdirs()
                    EngineChannel.save(file,raw)
                }
                current=next
                online=true
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { /* Keep the last verified snapshot on outage. */ }
            checkedAt=SystemClock.elapsedRealtime()
        }
        current to online
    }

    private fun verified(bytes: ByteArray,p: PagePart): ByteArray {
        require(bytes.size==p.size)
        val actual=MessageDigest.getInstance("SHA-256").digest(bytes)
        require(actual.indices.all { (actual[it].toInt() and 255)==p.digest.substring(it*2,it*2+2).toInt(16) })
        return bytes
    }
    private fun cached(file: File,p: PagePart): ByteArray? = try {
        if (file.length()==p.size.toLong()) verified(file.readBytes(),p) else null
    } catch (_: Exception) { null }

    private fun download(ctx: Context,file: File,p: PagePart,wifiOnly: Boolean): ByteArray {
        val raw=EngineChannel.fetch(ctx,"${EngineChannel.FILES}/pages/v1/${p.digest}.dex",p.size,wifiOnly)
        verified(raw,p)
        file.parentFile!!.mkdirs()
        EngineChannel.save(file,raw)
        return raw
    }

    suspend fun prefetch(ctx: Context)=withContext(Dispatchers.IO) {
        val (snapshot,live)=catalog(ctx,false)
        if (!live || snapshot==null) return@withContext
        for ((name,part) in snapshot.pages) {
            ensureActive()
            if (!EngineChannel.wifi(ctx)) break
            val page=PlayPage.valueOf(name)
            locks.getValue(page).withLock {
                val file=File(root(ctx),"${page.name}/${part.digest}.dex")
                if (cached(file,part)==null) try { download(ctx,file,part,true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Retry on demand. */ }
            }
        }
    }

    private fun execute(page: PlayPage,part: PagePart,bytes: ByteArray): PageResult.Ready {
        // The exact verified bytes are loaded in memory. Never resolve code via a writable path.
        val loader=InMemoryDexClassLoader(ByteBuffer.wrap(bytes),PageProgram::class.java.classLoader)
        val cls=loader.loadClass("cn.songxu.pages.live."+page.name)
        require(cls.classLoader===loader)
        val program=cls.asSubclass(PageProgram::class.java).getConstructor().newInstance()
        val rows=program.build(page.name,defaults(page))
        return PageResult.Ready(validatedRows(defaults(page),rows),part.revision)
    }

    suspend fun enter(ctx: Context,page: PlayPage,approved: PagePart?,force: Boolean): PageResult =
        withContext(Dispatchers.IO) {
            val (snapshot,live)=catalog(ctx,force)
            val dir=File(root(ctx),page.name)
            val active=File(dir,"active")
            val name=page.name
            locks.getValue(page).withLock {
                val good=read(active)?.pages?.get(name)
                val part=snapshot?.pages?.get(name)
                fun fallback(): PageResult.Ready {
                    if (good!=null) {
                        val bytes=cached(File(dir,"${good.digest}.dex"),good)
                        if (bytes!=null) try { return execute(page,good,bytes) }
                        catch (_: Exception) {} catch (_: LinkageError) {}
                    }
                    return builtin(page)
                }
                if (part==null || (good!=null && part!=good && part.revision<=good.revision))
                    return@withLock fallback()
                val file=File(dir,"${part.digest}.dex")
                var bytes=cached(file,part)
                if (bytes==null) {
                    if (!live) return@withLock fallback()
                    if (!EngineChannel.wifi(ctx) && approved!=part) return@withLock PageResult.Confirm(part)
                    bytes=try { download(ctx,file,part,approved!=part) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { return@withLock PageResult.Retry }
                }
                ensureActive()
                val result=try { execute(page,part,bytes) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { return@withLock fallback() }
                    catch (_: LinkageError) { return@withLock fallback() }
                if (part!=good) try {
                    val catalog=File(root(ctx),"catalog").readBytes()
                    if (decode(catalog).pages[name]==part) {
                        EngineChannel.save(active,catalog)
                        dir.listFiles()?.filter { it.extension=="dex" && it!=file }?.forEach { it.delete() }
                    }
                } catch (_: Exception) { /* Revalidate at the next entry. */ }
                result
            }
        }
}
