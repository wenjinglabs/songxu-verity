package com.tungsten.fcl.activity

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CloudDialogueTest {
    private fun messages(line:String)=JsonArray().apply {
        add(JsonObject().apply { addProperty("role","system");addProperty("content","Distant and quiet. Private context") })
        add(JsonObject().apply { addProperty("role","user");addProperty("content",line) })
    }
    private fun reply()=JsonObject().apply { addProperty("zh","你好");addProperty("en","Hi") }
    @Test fun sharedAndMinimized() {
        val turns=mutableListOf<JsonObject>()
        val session=CloudDialogue("Alex",1,{true}) { turns.add(it);reply() }
        assertNull(session.game(messages("<Sam> 他人发言")))
        assertNull(session.game(messages("<SYSTEM> private")))
        assertEquals("Hi",session.game(messages("[13:02:10] <Alex> 你好"))!!.speech())
        assertEquals("你好",session.phone("我刚才说了什么")!!.subtitle())
        assertEquals(2,turns.size)
        assertEquals("distant",turns.first()["persona"].asString)
        assertFalse(turns.toString().contains("Alex"))
        assertFalse(turns.toString().contains("Private context"))
        assertEquals("你好",turns.last()["history"].asJsonArray[0].asJsonObject["player"].asString)
        repeat(8) { session.phone("继续") }
        assertEquals(4,turns.last()["history"].asJsonArray.size())
    }
    @Test fun optOutAndStale() {
        var consent=false
        var calls=0
        val session=CloudDialogue("Alex",0,{consent}) { calls++;consent=false;reply() }
        assertNull(session.phone("你好"))
        assertEquals(0,calls)
        consent=true
        assertNull(session.phone("取消"))
        assertEquals(1,calls)
    }
    @Test fun invalidOrOffline() {
        var calls=0
        val session=CloudDialogue("Alex",0,{true}) {calls++;throw java.io.IOException()}
        assertNull(session.phone("hello"))
        assertNull(session.phone("hello"))
        assertEquals(1,calls)
        assertNull(CloudDialogue("Alex",0,{true}) { reply().apply {addProperty("zh","[sound:unknown]")}}.phone("测试"))
    }
    @Test fun configurationIsManaged(){
        val root=java.nio.file.Files.createTempDirectory("verity-settings").toFile()
        try {
            val config=File(root,"config/verity-common.toml")
            config.parentFile!!.mkdirs()
            val old="[AISettings]\naiModel = \"other\"\napiKey = \"user-provided\"\n"
            config.writeText(old)
            PlayOptions.managed(root,root)
            PlayOptions.attach(root,1234,"sxlocal_"+"a".repeat(32))
            assertTrue(config.readText().contains("127.0.0.1:1234/v1/"))
            assertFalse(config.readText().contains("user-provided"))
            PlayOptions.managed(root,root)
            assertTrue(PlayOptions.acceptsLocal(root))
            assertFalse(config.readText().contains("1234"))
            assertEquals(old,File(root,"before-managed-verity.toml").readText())
        } finally { root.deleteRecursively() }
    }
}
