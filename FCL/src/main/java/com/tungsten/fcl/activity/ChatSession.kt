package com.tungsten.fcl.activity

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object ChatSession {
    @Volatile internal var server: DialogServer? = null
        private set

    @Synchronized fun skip(root: File) {
        stop()
        PlayOptions.detach(root)
        File(root, "mods/songxu-dialog.jar").delete()
    }

    @Synchronized fun prepare(context: Context, root: File, player:String) {
        server?.endWorld()
        server?.stop()
        server=null
        val addon=File(root, "mods/songxu-dialog.jar")
        val prefs=context.getSharedPreferences("play_options",0)
        if (!prefs.getBoolean("local_chat",true)) {
            PlayOptions.detach(root)
            addon.delete()
            return
        }
        val tone=prefs.getInt("tone",0).coerceIn(0,2)
        val bridge=DialogServer(context.assets.open("verity-lines.txt").use { lines ->
            context.assets.open("verity-english.txt").use { LocalDialogue(lines,it,tone) }
        },root)
        bridge.cloudFactory=java.util.function.Supplier {
            if (!prefs.getBoolean("cloud_chat_v1",false)) null
            else {
                lateinit var world:CloudDialogue
                world=CloudDialogue(player,tone,allowed={
                    bridge.cloud===world && bridge.inWorld && server===bridge &&
                        prefs.getBoolean("cloud_chat_v1",false) && prefs.getBoolean("local_chat",true)
                })
                world
            }
        }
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
        old.endWorld()
        server=null
        Thread({
            old.stop()
        }, "dialog-cleanup").start()
    }
}
