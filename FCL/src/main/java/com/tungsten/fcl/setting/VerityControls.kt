package com.tungsten.fcl.setting

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tungsten.fcl.control.data.ControlViewGroup
import com.tungsten.fclauncher.utils.FCLPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Independent FCL profile. Never replace a saved profile or change the global game settings. */
internal object VerityControls {
    private const val STOCK = "00000000"
    private const val EXPLORE = "76402401"
    const val OPTION = "verity_explore_controls"
    var available by mutableStateOf(false)
        private set
    @Volatile private var stockUnchanged = false

    // Older versions added optional event fields when serializing the bundled layout.
    // Compare canonical groups including labels, positions, styles, triggers and key codes.
    private fun groups(json: JsonObject) = json.getAsJsonArray("viewGroups").map {
        val codec = ControlViewGroup.Serializer()
        codec.serialize(codec.deserialize(it, null, null), null, null)
    }

    private fun stockMatches(context: Context): Boolean {
        val file = File(FCLPath.CONTROLLER_DIR, "$STOCK.json")
        if (!file.isFile || file.length() > 256 * 1024) return false
        val saved = JsonParser.parseString(file.readText()).asJsonObject
        val bundled = context.assets.open("controllers/$STOCK.json").bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject
        }
        return saved["id"] == bundled["id"] && saved["name"] == bundled["name"] &&
            saved["author"] == bundled["author"] && groups(saved) == groups(bundled)
    }

    suspend fun prepare(context: Context) {
        if (available) return
        val existing = Controllers.getControllers().any { it.id == EXPLORE }
        val added = withContext(Dispatchers.IO) {
            stockUnchanged = runCatching { stockMatches(context) }.getOrDefault(false)
            if (existing || File(FCLPath.CONTROLLER_DIR, "$EXPLORE.json").exists()) null
            else runCatching {
                context.assets.open("controllers/$EXPLORE.json").bufferedReader().use {
                    Controller.GSON.fromJson(it, Controller::class.java)
                }.also { check(it.id == EXPLORE && it.viewGroups().isNotEmpty()) }
            }.getOrNull()
        }
        if (added != null && Controllers.getControllers().none { it.id == EXPLORE }) {
            Controllers.addController(added)
        }
        available = Controllers.getControllers().any { it.id == EXPLORE }
    }

    fun selected(context: Context, original: String): Boolean =
        available && context.getSharedPreferences("play_options",0)
            .getBoolean(OPTION, original == STOCK && stockUnchanged)

    fun forLaunch(context: Context, original: String): String =
        if (selected(context, original) && Controllers.getControllers().any { it.id == EXPLORE }) EXPLORE
        else original
}
