package com.tungsten.fcl.activity

import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Shared only by the Android launcher and the embedded JVM in this process. */
internal object GameHud {
    private val name = "hud-" + UUID.randomUUID()
    private var current: HudServer? = null
    private var owner: JVMActivity? = null
    var connected by mutableStateOf(false)
        private set

    @JvmStatic fun argument(context: Context) = "-Dsongxu.hud=" + File(context.cacheDir, name).absolutePath

    @JvmStatic fun attach(activity: JVMActivity, voice: PhoneVoice?) {
        if (!RoomSession.hasPlan() && voice == null) return
        connected = false
        current?.close()
        owner = activity
        val server = HudServer(File(activity.cacheDir, name).toPath()) { active ->
            activity.runOnUiThread { if (owner === activity) connected = active }
        }
        current = server
        activity.lifecycleScope.launch {
            snapshotFlow { RoomSession.hud() to voice?.hud() }.collect { (room, line) ->
                server.publish(room.first, room.second, room.third, line?.first.orEmpty(), line?.second.orEmpty())
            }
        }
        Thread(server, "Verity HUD").apply { isDaemon = true; start() }
    }

    @JvmStatic fun detach(activity: JVMActivity) {
        if (owner !== activity) return
        owner = null
        connected = false
        current?.close()
        current = null
    }
}
