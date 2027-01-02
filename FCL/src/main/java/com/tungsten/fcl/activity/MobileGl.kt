package com.tungsten.fcl.activity

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import cn.songxu.download.ComponentFiles
import cn.songxu.download.ParallelFile
import cn.songxu.download.Support
import cn.songxu.download.Transfer
import com.mio.data.Renderer
import java.io.File
import java.io.FileOutputStream
import java.io.SequenceInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.Collections
import java.util.zip.GZIPInputStream

/** Download only the core. Both backends use system drivers, with no external APK or shared storage. */
internal object MobileGl {
    enum class Mode(val label:String, val backend:String) {
        DEFAULT("默认渲染器",""), GLES("MobileGL · OpenGL ES","DirectGLES"),
        VULKAN("MobileGL · Vulkan","DirectVulkan")
    }

    data class Device(val gles:Boolean, val vulkan:Boolean) {
        fun supports(mode:Mode)=when(mode) {
            Mode.DEFAULT -> true
            Mode.GLES -> gles
            Mode.VULKAN -> vulkan
        }
    }

    fun device(ctx:Context):Device {
        val es=ctx.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        val vk=ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION,0x400000)
        return Device(es>=0x30000,vk)
    }

    fun gpu():String {
        if(Support.renderer.isBlank()) runCatching { com.mio.util.isAdrenoGPU() }
        return Support.renderer.take(48).ifBlank { "未识别 GPU" }
    }

    private const val MODE="mobilegl_mode"
    private const val PENDING="mobilegl_starting"
    private const val NOTE="mobilegl_notice"
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("play_options",0)
    fun mode(ctx:Context)=Mode.values().firstOrNull { it.name==prefs(ctx).getString(MODE,null) } ?: Mode.DEFAULT
    fun note(ctx:Context)=prefs(ctx).getString(NOTE,"").orEmpty()
    fun choose(ctx:Context,mode:Mode) {
        prefs(ctx).edit().putString(MODE,mode.name).remove(NOTE).remove(PENDING).apply()
    }

    private fun binary(ctx:Context)=File(ctx.noBackupFilesDir,"mobilegl/${MobileGlParts.HASH}/libMobileGL.so")
    fun hasFile(ctx:Context)=binary(ctx).length()==MobileGlParts.SIZE

    // The override is scoped to one prepared Verity launch. Never rewrite the user's FCL profile.
    @Volatile private var prepared:Renderer?=null
    @Volatile private var started:Long=0
    fun renderer(mode:Mode,dir:File):Renderer {
        require(mode!=Mode.DEFAULT)
        val lib="libMobileGL.so"
        val name="MobileGL-"+mode.backend
        return Renderer(name,mode.label,lib,lib,dir.absolutePath,null,
            listOf("LIBGL_ES=3","MOBILEGL_BACKEND_TYPE="+mode.backend,"MOBILEGL_TRANSPORT=monolith",
                "POJAVEXEC_EGL="+File(dir,lib).absolutePath),
            id="songxu-"+name,pojavRendererId="opengles3")
    }

    @JvmStatic fun resolve(version:String,original:Renderer):Renderer =
        if(version==PlayPerformance.VERSION) prepared ?: original else original

    fun recover(ctx:Context) {
        if(started==0L && prefs(ctx).getBoolean(PENDING,false))
            fallback(ctx,"上次 MobileGL 启动未完成，已恢复默认渲染器。可在设置中重新选择。")
    }

    private fun fallback(ctx:Context,reason:String) {
        prepared=null
        prefs(ctx).edit().remove(MODE).remove(PENDING).putString(NOTE,reason).commit()
    }

    fun prepare(ctx:Context,mode:Mode,job:Transfer) {
        prepared=null
        if(mode==Mode.DEFAULT) return
        try {
            if(!device(ctx).supports(mode)) return fallback(ctx,"设备不支持所选图形接口，已恢复默认渲染器。")
            val lib=binary(ctx)
            job.phase("检查 MobileGL","",0,true)
            val dir=lib.parentFile!!
            check(dir.mkdirs() || dir.isDirectory)
            if(!verified(lib)) {
                val parts=ComponentFiles.fetch(dir,"下载 MobileGL",MobileGlParts.blocks)
                job.phase("解压 MobileGL","",MobileGlParts.SIZE,true)
                install(lib,parts,job)
                parts.forEach { it.delete() }
            }
            job.check()
            prepared=renderer(mode,dir)
        } catch(e:java.util.concurrent.CancellationException) {
            throw e
        } catch(e:Exception) {
            job.check()
            android.util.Log.w("MobileGL","Core unavailable",e)
            fallback(ctx,"MobileGL 准备失败，已恢复默认渲染器。检查网络和存储空间后可重新选择。")
        }
    }

    private fun verified(file:File)=!Files.isSymbolicLink(file.toPath()) && !file.canWrite() &&
        ParallelFile.valid(file,MobileGlParts.SIZE,MobileGlParts.HASH)

    fun install(lib:File,parts:List<File>,job:Transfer) {
        val tmp=File.createTempFile("mobilegl-",".tmp",lib.parentFile)
        try {
            FileOutputStream(tmp).use { out ->
                check(tmp.setReadOnly())
                val streams=Collections.enumeration(parts.map { it.inputStream() })
                SequenceInputStream(streams).use { stream ->
                    GZIPInputStream(stream).use { input ->
                        val buf=ByteArray(65536)
                        var size=0L
                        while(true) {
                            job.check()
                            val n=input.read(buf)
                            if(n<0) break
                            size+=n
                            check(size<=MobileGlParts.SIZE)
                            out.write(buf,0,n)
                            job.advance(n.toLong())
                        }
                    }
                }
                out.fd.sync()
            }
            check(verified(tmp))
            job.check()
            Files.move(tmp.toPath(),lib.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    // Mark only the actual game thread, after permission prompts, downloads and room negotiation.
    @JvmStatic fun arm(ctx:Context,renderer:Renderer):Boolean {
        if(renderer!==prepared) return true
        if(!prefs(ctx).edit().putBoolean(PENDING,true).commit()) return false
        started=SystemClock.elapsedRealtime().coerceAtLeast(1)
        return true
    }

    @JvmStatic fun isPrepared(renderer:Renderer)=renderer===prepared
    @JvmStatic fun failed(renderer:Renderer,handle:Long)=isPrepared(renderer) && handle==0L

    @JvmStatic fun frame(ctx:Context,grabbing:Boolean) {
        val since=started
        if(since==0L) return
        val now=SystemClock.elapsedRealtime()
        if(first==0L) first=now
        if(grabbing || now-first>=30000L) complete(ctx,false)
    }
    private var first=0L
    @JvmStatic fun complete(ctx:Context,sync:Boolean) {
        if(started==0L) return
        started=0
        first=0
        val edit=prefs(ctx).edit().remove(PENDING)
        if(sync) edit.commit() else edit.apply()
    }
}
