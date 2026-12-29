package com.tungsten.fcl.setting

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tungsten.fcl.control.data.ControlButtonStyle
import com.tungsten.fcl.control.data.ControlDirectionStyle
import com.tungsten.fcl.control.data.ControlViewGroup
import com.tungsten.fclauncher.utils.FCLPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Independent FCL profile. Never replace a saved profile or change the global game settings. */
internal object VerityControls {
    private const val STOCK = "00000000"
    private const val PREVIOUS = "76402401"
    private const val STICK = "76402501"
    private const val EXPLORE = "76402601"
    private const val OLD_OPTION = "verity_explore_controls"
    private const val STICK_OPTION = "verity_joystick_controls"
    const val OPTION = "verity_auto_sprint_controls"
    var available by mutableStateOf(false)
        private set
    @Volatile private var stockUnchanged = false

    @Volatile private var customizedPrevious = false
    @Volatile private var customizedStick = false

    // Older versions added optional event fields when serializing the bundled layout.
    // Compare canonical groups including labels, positions, styles, triggers and key codes.
    private fun groups(json: JsonObject) = json.getAsJsonArray("viewGroups").map {
        val codec = ControlViewGroup.Serializer()
        codec.serialize(codec.deserialize(it, null, null), null, null)
    }

    // Compare saved style values after parsing. Android stores ARGB as signed integers.
    private fun styles(json: JsonObject) = listOf(
        json.getAsJsonArray("buttonStyles").map {
            val codec = ControlButtonStyle.Serializer()
            codec.serialize(codec.deserialize(it, null, null), null, null)
        },
        json.getAsJsonArray("directionStyles").map {
            val codec = ControlDirectionStyle.Serializer()
            codec.serialize(codec.deserialize(it, null, null), null, null)
        }
    )

    private fun unchanged(context: Context, id: String): Boolean {
        val file = File(FCLPath.CONTROLLER_DIR, "$id.json")
        if (!file.isFile || file.length() > 256 * 1024) return false
        val saved = JsonParser.parseString(file.readText()).asJsonObject
        val bundled = context.assets.open("controllers/$id.json").bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject
        }
        return saved["id"] == bundled["id"] && saved["name"] == bundled["name"] &&
            saved["author"] == bundled["author"] && groups(saved) == groups(bundled) &&
            (id == STOCK || styles(saved) == styles(bundled))
    }

    suspend fun prepare(context: Context) {
        if (available) return
        val existing = Controllers.getControllers().any { it.id == EXPLORE }
        val previous = Controllers.getControllers().any { it.id == PREVIOUS }
        val stick = Controllers.getControllers().any { it.id == STICK }
        val added = withContext(Dispatchers.IO) {
            stockUnchanged = runCatching { unchanged(context, STOCK) }.getOrDefault(false)
            customizedPrevious = previous && !runCatching { unchanged(context, PREVIOUS) }.getOrDefault(false)
            customizedStick = stick && !runCatching { unchanged(context, STICK) }.getOrDefault(false)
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

    // Keep the old choice as a fallback. No migration writes to the player's profiles.
    private fun usedPrevious(context: Context, original: String): Boolean =
        context.getSharedPreferences("play_options", 0)
            .getBoolean(OLD_OPTION, original == STOCK && stockUnchanged)

    private fun usedStick(context: Context, original: String): Boolean =
        context.getSharedPreferences("play_options", 0)
            .getBoolean(STICK_OPTION, !customizedPrevious && usedPrevious(context, original))

    fun selected(context: Context, original: String): Boolean =
        available && context.getSharedPreferences("play_options", 0)
            .getBoolean(OPTION, !customizedStick && usedStick(context, original))

    fun forLaunch(context: Context, original: String): String {
        val layouts = Controllers.getControllers()
        if (selected(context, original) && layouts.any { it.id == EXPLORE }) return EXPLORE
        if (customizedStick && usedStick(context, original) && layouts.any { it.id == STICK }) return STICK
        if (customizedPrevious && usedPrevious(context, original) && layouts.any { it.id == PREVIOUS }) return PREVIOUS
        return original
    }

    @JvmStatic fun usesSprint(context: Context, original: String): Boolean =
        forLaunch(context, original) == EXPLORE
}
