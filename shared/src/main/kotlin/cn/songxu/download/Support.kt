package cn.songxu.download

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Private receipts and opt-in are files, not process-local SharedPreferences caches. */
object Support {
    private val worker by lazy { Executors.newSingleThreadScheduledExecutor() }
    private lateinit var app: Context
    private var engine = ""
    private val dir get() = app.noBackupFilesDir.resolve("support1").apply { mkdirs() }
    private val consent get() = dir.resolve("enabled")
    private fun id() = (UUID.randomUUID().toString()+UUID.randomUUID()).replace("-","")
    private fun write(file: File, text: String) {
        val tmp=File.createTempFile("wip", ".tmp",file.parentFile)
        try { tmp.writeText(text); check(tmp.renameTo(file)) } finally { tmp.delete() }
    }
    fun enabled() = ::app.isInitialized && consent.exists()
    fun enable(value: Boolean) {
        if(value) {
            if (!enabled()) write(consent,System.currentTimeMillis().toString())
            drain()
        } else {
            check(!consent.exists() || consent.delete())
            dir.listFiles()?.filter { it.name.startsWith("q-") }?.forEach { it.delete() }
        }
    }
    private fun safe(s:String)=s.filter { it in 'a'..'z'||it in 'A'..'Z'||it in '0'..'9'||it in "_.$:-; " }
    private fun device(s:String)=s.filter { it.isLetterOrDigit()||it in " ()-._" }.take(38)
    private fun role(name:String)=safe(name.substringAfter(':',"main")).take(24)
    fun details():JSONObject {
        val mem=ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mem)
        return JSONObject().put("apk", app.packageManager.getPackageInfo(app.packageName,0).versionName)
            .put("engine",engine).put("process",role(Application.getProcessName()))
            .put("sdk",Build.VERSION.SDK_INT.toString()).put("model",device(Build.MANUFACTURER+" "+Build.MODEL))
            .put("ramMB",(mem.totalMem/1048576).toString()).put("time",System.currentTimeMillis().toString())
    }
    // Deliberately exclude messages, paths, Android logs, arguments, and user input.
    fun trace(t:Throwable):String = generateSequence(t){it.cause}.take(3)
        .flatMap { it.stackTrace.asSequence().take(12) }
        .joinToString(";") { it.className+"."+it.methodName+":"+it.lineNumber }
        .let(::safe).take(3000)
    fun event(kind:String,stage:String,t:Throwable?=null,extra:JSONObject=JSONObject()) {
        runCatching {
            if(!enabled()) return
            val data=details().put("stage",safe(stage).take(64))
            if(t!=null) data.put("error",safe(t.javaClass.name)).put("frames",trace(t))
            extra.keys().forEach { data.put(it,extra.get(it).toString()) }
            val files=dir.listFiles()?.filter { it.name.startsWith("q-") }.orEmpty()
            if(files.size>=24) files.minByOrNull { it.lastModified() }?.delete()
            val key=id()
            if(!enabled())return
            write(dir.resolve("q-"+key),JSONObject().put("receipt",key).put("kind",kind).put("details",data).toString())
        }
    }
    @JvmStatic fun install(context:Context,version:String) {
        if(::app.isInitialized) return
        app=context.applicationContext ?: context
        engine=version
        val old=Thread.getDefaultUncaughtExceptionHandler()
        if(old!=null) Thread.setDefaultUncaughtExceptionHandler { thread,e ->
            try { event("crash","uncaught",e) } finally { old.uncaughtException(thread,e) }
        }
        if(Application.getProcessName()==app.packageName) {
            worker.execute { runCatching { exits() } }
            worker.scheduleWithFixedDelay({runCatching { flush() }},5,75,TimeUnit.SECONDS)
        }
    }
    private fun exits() {
        if(!enabled() || Build.VERSION.SDK_INT<30) return
        val last=dir.resolve("lastExit")
        val since=maxOf(consent.readText().toLong(),if(last.exists()) last.readText().toLong() else 0L)
        var latest=since
        app.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(app.packageName,0,16)
            ?.filter { it.timestamp>since }?.sortedBy { it.timestamp }?.forEach {
                latest=maxOf(latest,it.timestamp)
                val type=when(it.reason) {
                    ApplicationExitInfo.REASON_ANR -> "anr"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "oom"
                    ApplicationExitInfo.REASON_CRASH -> "crash"
                    else -> return@forEach
                }
                // Exit history may predate an update. Do not attribute it to the current binary.
                event(type,"system_exit",extra=JSONObject().put("process",role(it.processName))
                    .put("pssMB",it.pss/1024).put("time",it.timestamp).put("engine","").put("apk",""))
            }
        if(latest>since) write(last,latest.toString())
    }
    fun drain(){if(enabled())worker.execute {runCatching{flush()}}}
    private fun flush() {
        if(!enabled())return
        dir.listFiles()?.filter { it.name.startsWith("q-") && it.lastModified()<System.currentTimeMillis()-7*86400000L }?.forEach { it.delete() }
        dir.listFiles()?.filter { it.name.startsWith("q-") }?.sortedBy { it.lastModified() }?.take(8)?.forEach { f->
            if(!enabled())return
            if(f.lastModified()<System.currentTimeMillis()-7*86400000L){ f.delete();return@forEach }
            val body=JSONObject(f.readText())
            val result=try { request(body,false) } catch(e:Invalid){ f.delete();return@forEach }
            if(!enabled())return
            if(body.optString("kind")!="performance")write(dir.resolve("diagnosis"),result.getString("code"))
            f.delete()
        }
    }
    @Volatile var renderer=""
    fun performance(data:JSONObject) {
        if(enabled()) worker.execute {runCatching {
            data.put("pssMB",android.os.Debug.getPss()/1024)
            if(renderer.isNotEmpty()) data.put("gpu",device(renderer))
            event("performance","surface",extra=data)
        }}
    }
    fun lastCode()=runCatching {dir.resolve("diagnosis").readText()}.getOrDefault("")
    private class Invalid:IOException()
    private fun request(body:JSONObject,lookup:Boolean):JSONObject {
        val conn=URL(EngineChannel.UPDATE_API+"/support/v1/"+if(lookup)"status" else "send").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.connectTimeout=6000;conn.readTimeout=9000
            conn.requestMethod="POST";conn.doOutput=true;conn.useCaches=false
            conn.setRequestProperty("Content-Type","application/json")
            val bytes=body.toString().toByteArray()
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use {it.write(bytes)}
            if(conn.responseCode==404 && lookup)return JSONObject().put("state","expired")
            if(conn.responseCode in listOf(400,413,422))throw Invalid()
            check(conn.responseCode==200)
            return JSONObject(conn.inputStream.bufferedReader().use {it.readText()}).also{
                check(it.getString("code").matches(Regex("HD-[A-Z2-9]{10}")))
            }
        } finally {conn.disconnect()}
    }
    fun newReceipt()=id()
    fun send(key:String,kind:String,note:String,photo:ByteArray?,data:JSONObject):String {
        val body=JSONObject().put("receipt",key).put("kind",kind).put("note",note).put("details",data)
        if(photo!=null)body.put("photo",android.util.Base64.encodeToString(photo,android.util.Base64.NO_WRAP))
        val result=request(body,false).put("category",kind)
        write(dir.resolve("ticket-"+key),result.toString())
        return result.getString("code")
    }
    fun tickets(refresh:Boolean):List<JSONObject> {
        val cutoff=System.currentTimeMillis()-30*86400000L
        return dir.listFiles()?.filter {it.name.startsWith("ticket-")}?.sortedByDescending {it.lastModified()}?.mapNotNull { file->
            if(file.lastModified()<cutoff){file.delete();return@mapNotNull null}
            val ticket=JSONObject(file.readText())
            if(refresh && ticket.optString("state")!="expired"){
                val stamp=file.lastModified()
                val result=request(JSONObject().put("receipt",file.name.substringAfter("-")),true)
                ticket.put("state",result.getString("state")).put("reply",result.optString("reply"))
                write(file,ticket.toString());file.setLastModified(stamp)
            }
            ticket
        }.orEmpty()
    }
}
