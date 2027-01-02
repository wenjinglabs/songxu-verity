package com.tungsten.fcl.activity

import cn.songxu.download.EngineChannel
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One instance per world. No raw system prompts, other players, audio, or tool calls go upstream. */
internal class CloudDialogue(
    private val player:String,
    private val tone:Int,
    private val allowed:()->Boolean,
    private val ask:(JsonObject)->JsonObject = ::complete
) {
    companion object {
        private const val API=EngineChannel.UPDATE_API+"/ai/v1/"
        private val http by lazy {
            OkHttpClient.Builder().connectTimeout(2,TimeUnit.SECONDS)
                .callTimeout(8,TimeUnit.SECONDS).retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).build()
        }
        private fun request(route:String, data:JsonObject?=null):JsonObject {
            val req=Request.Builder().url(API+route)
            if(data!=null) req.post(data.toString().toRequestBody("application/json".toMediaType()))
            val call=http.newCall(req.build())
            if(data==null) call.timeout().timeout(2500,TimeUnit.MILLISECONDS)
            return call.execute().use {
                check(it.isSuccessful)
                val body=it.peekBody(4097)
                check(body.contentLength()<=4096)
                JsonParser.parseString(body.string()).asJsonObject
            }
        }
        fun available()=runCatching {
            val status=request("status")
            status["version"].asInt==1 && status["enabled"].asBoolean
        }.getOrDefault(false)
        private fun complete(body:JsonObject)=request("chat",body)
        private val chatLine=Regex("""(?:\[\d{1,2}:\d{2}(?::\d{2})?\]\s*)?<([a-zA-Z0-9_]{3,16})>\s*(.+)""")
    }

    private val history=ArrayDeque<JsonObject>()
    private val busy=AtomicBoolean()
    @Volatile private var persona="normal"
    @Volatile private var cooldown=0L

    fun game(messages:JsonArray):LocalDialogue.Line? {
        if(!allowed()) return null
        val items=messages.filter { it.isJsonObject }.map { it.asJsonObject }
        val role=items.firstOrNull { it["role"]?.asString=="system" }
        if(role!=null) {
            val prompt=LocalDialogue.content(role)
            persona=when {
                "towering 6.5m monster form" in prompt -> "monster"
                "mascot voice keeps cracking" in prompt -> "unstable"
                "Distant and quiet" in prompt -> "distant"
                else -> "normal"
            }
        }
        val latest=items.lastOrNull() ?: return null
        if(latest["role"]?.asString!="user") return null
        val match=chatLine.matchEntire(LocalDialogue.content(latest).trim()) ?: return null
        if(match.groupValues[1]!=player) return null
        return phone(match.groupValues[2])
    }

    fun phone(text:String):LocalDialogue.Line? {
        if(!allowed() || text.isBlank() || text.length>256 || text.any { it.isISOControl() } ||
            text.trimStart().startsWith("/") || System.nanoTime()<cooldown || !busy.compareAndSet(false,true)) return null
        try {
            val payload=JsonObject().apply {
                addProperty("text",text)
                addProperty("persona",persona)
                addProperty("tone",tone.coerceIn(0,2))
                add("history",JsonArray().also { history.forEach(it::add) })
            }
            if(!allowed()) return null
            val result=ask(payload)
            if(!allowed()) return null
            val zh=result["zh"].asString
            val en=result["en"].asString
            check(zh.isNotBlank() && zh.length<=160 && en.isNotBlank() && en.length<=280)
            check(listOf(zh,en).all { s-> !s.trimStart().startsWith("/") && s.none { it.isISOControl() || it in "[]<>§{}" } })
            if(history.size>=4) history.removeFirst()
            history.addLast(JsonObject().apply { addProperty("player",text); addProperty("verity",zh) })
            return LocalDialogue.Line(zh,en)
        } catch(_:Exception) {
            cooldown=System.nanoTime()+TimeUnit.SECONDS.toNanos(30)
            return null
        } finally { busy.set(false) }
    }
}
