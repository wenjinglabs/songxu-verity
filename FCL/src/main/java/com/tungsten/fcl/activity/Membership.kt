package com.tungsten.fcl.activity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import com.tungsten.fcl.BuildConfig
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal class Membership(context: Context) : DialogServer.Allowance {
    private val dir = context.noBackupFilesDir
    private val credential = File(dir, "verity-session")
    private val origin = BuildConfig.VERITY_MEMBER_ORIGIN
    val online = origin.isNotEmpty()
    val demo = (BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "preview") && !online
    val plan = ChatPlan(dir, demo, System::currentTimeMillis)
    private val identity = "https://account.ggaag.com/api/v2/apps/"
    private val tokenPattern = Regex("sxapp_[a-f0-9]{64}")
    private fun token() = if (online && credential.isFile) credential.readText().takeIf { tokenPattern.matches(it) } else null

    data class Extra(val account: String, val until: Long, val left: Int)

    private fun post(url: String, key: String, body: JSONObject): JSONObject {
        require(tokenPattern.matches(key))
        val http = URL(url).openConnection() as HttpsURLConnection
        try {
            http.requestMethod = "POST"
            http.doOutput = true
            http.useCaches = false
            http.instanceFollowRedirects = false
            http.connectTimeout = 5000
            http.readTimeout = 7000
            http.setRequestProperty("Authorization","Bearer $key")
            http.setRequestProperty("Content-Type","application/json")
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            check(http.responseCode == 200)
            return JSONObject(http.inputStream.bufferedReader().use { it.readText() })
        } finally { http.disconnect() }
    }

    private fun app() = JSONObject().put("app","verity")
    private fun disconnect(key: String) { post(identity+"disconnect",key,app()) }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val key = token()
        if (key != null) {
            credential.delete()
            runCatching { disconnect(key) }.isSuccess
        } else true
    }

    // Scoped device authorization. A browser only sees the request id.
    suspend fun login(host: MainActivity, confirm: suspend (String) -> Boolean) = withContext(Dispatchers.IO) {
        check(online)
        val key = "sxapp_" + ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val reply = post(identity+"start", key, app().put("platform","android"))
        var saved=false
        try {
            val id=reply.getString("id")
            val code=reply.getString("code")
            val url="https://account.ggaag.com/account/#app=$id"
            check(id.matches(Regex("[0-9a-f]{64}")) && code.matches(Regex("[A-F0-9]{10}")) &&
                reply.getString("url")==url && reply.getString("app")=="verity" && reply.getString("platform")=="android")
            val end=SystemClock.elapsedRealtime()+300000
            withContext(Dispatchers.Main) {
                if (!confirm(code)) throw CancellationException()
                host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
            }
            while (SystemClock.elapsedRealtime()<end) {
                delay(5300)
                val result=post(identity+"status",key,app())
                if (result.optString("state")=="pending") continue
                check(result.getString("state")=="approved" && result.getInt("generation")==2 &&
                    result.getString("app")=="verity" && result.getString("account").matches(Regex("[1-9][0-9]{5,17}")))
                ensureActive()
                credential.writeText(key)
                saved=true
                break
            }
            check(saved)
        } finally {
            if (!saved) runCatching { disconnect(key) }
        }
    }

    fun signedIn() = token()!=null
    fun extra(): Extra? {
        val key=token() ?: return null
        val result=post("$origin/status",key,JSONObject())
        return Extra(result.getString("account"),result.getLong("until"),result.getInt("left"))
    }
    override fun available(): Boolean = plan.status().remaining()>0 || (extra()?.left ?: 0)>0
    override fun exhausted(): String {
        if (demo && plan.status().trialEnd==0L)
            return "今天的免费次数用完啦。明天再聊，或回到首页，在「设置」的「Verity 对话设置」里免费体验会员。"
        return "今天的对话次数用完啦，明天再聊吧。你可以继续玩游戏。"
    }
    override fun consume(): Boolean {
        if (plan.use()) return true
        val key=token() ?: return false
        val request=JSONObject().put("id",UUID.randomUUID().toString())
        return post("$origin/use",key,request).getBoolean("accepted")
    }
}

internal object ChatSession {
    private var server: DialogServer? = null

    @Synchronized fun prepare(context: Context, root: File, progress: (String) -> Unit) {
        server?.stop()
        server=null
        val addon=File(root, "mods/songxu-dialog.jar")
        if (!PlayOptions.acceptsLocal(root)) {
            addon.delete()
            return
        }
        val model=PocketModel.install(context.noBackupFilesDir,progress)
        val tone=context.getSharedPreferences("play_options",0).getInt("tone",0)
        val bridge=DialogServer(Membership(context),tone) { input -> PocketModel.answer(model,input) }
        val last=addon.toPath()
        val temp=Files.createTempFile(last.parent,"dialog",".tmp")
        try {
            context.assets.open(addon.name).use { Files.copy(it,temp,StandardCopyOption.REPLACE_EXISTING) }
            Files.move(temp,last,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            bridge.connect(root)
            server=bridge
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    @Synchronized fun stop() {
        val old=server ?: return
        server=null
        Thread({
            old.stop()
            PocketModel.close()
        }, "dialog-cleanup").start()
    }
}
