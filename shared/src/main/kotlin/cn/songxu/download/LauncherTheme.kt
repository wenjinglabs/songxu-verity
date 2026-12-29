package cn.songxu.download

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.haooz.nexioui.color.Hsv
import com.haooz.nexioui.theme.NexioColorScheme
import com.haooz.nexioui.theme.NexioDarkColorScheme
import com.haooz.nexioui.theme.NexioLightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.haooz.nexioui.theme.NexioTheme
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class Brightness(val label: String) { System("跟随系统"), Light("浅色"), Dark("深色") }
enum class Cover(val label: String) { Auto("随主题"), First("月下山谷"), Second("林间小屋") }

enum class Style(val label: String, val accent: Color, val scene: Int?) {
    Classic("经典蓝", NexioLightColorScheme.primary, null),
    Forest("松林绿", Hsv(166f, 85f, 46f).toColor(), 0),
    Lantern("灯火橙", Hsv(23f, 95f, 74f).toColor(), 1),
    Dusk("暮色紫", Hsv(263f, 62f, 73f).toColor(), 0),
    Custom("自选颜色", NexioLightColorScheme.primary, null)
}

data class Appearance(
    val mode: Brightness = Brightness.System,
    val cover: Cover = Cover.Auto,
    val style: Style = Style.Classic,
    val custom: Int = Style.Classic.accent.toArgb()
) {
    fun scene(dark: Boolean) = when (cover) {
        Cover.First -> 0
        Cover.Second -> 1
        Cover.Auto -> style.scene ?: if (dark) 1 else 0
    }

    fun scheme(dark: Boolean): NexioColorScheme {
        val base = if (dark) NexioDarkColorScheme else NexioLightColorScheme
        if (style == Style.Classic) return base
        val seed = if (style == Style.Custom) Color(custom).compositeOver(base.primary) else style.accent
        fun wash(surface: Color, amount: Float) = seed.copy(alpha=amount).compositeOver(surface)
        // Keep the same hue readable on the button and as text against a card.
        val ink = if (dark) NexioLightColorScheme.background else NexioDarkColorScheme.surface
        var primary = seed
        repeat(12) {
            if (if (dark) primary.luminance() < 0.32f else primary.luminance() > 0.145f) {
                primary = ink.copy(alpha=0.12f).compositeOver(primary)
            }
        }
        val onPrimary = if (dark) NexioDarkColorScheme.surface else NexioLightColorScheme.background
        val paper = wash(base.background, if (dark) 0.12f else 0.065f)
        val panel = wash(base.surface, if (dark) 0.12f else 0.10f)
        return base.copy(
            primary=primary, onPrimary=onPrimary, primaryContainer=primary, onPrimaryContainer=onPrimary,
            background=paper, surface=panel, surfaceVariant=paper, surfaceContainer=paper,
            surfaceContainerHigh=wash(base.surfaceContainerHigh,0.12f),
            surfaceContainerHighest=wash(base.surfaceContainerHighest,0.15f),
            secondary=wash(base.secondary,0.10f), secondaryVariant=wash(base.secondaryVariant,0.10f),
            secondaryContainer=wash(base.secondaryContainer,0.12f),
            tertiaryContainer=wash(base.background,0.13f), onTertiaryContainer=primary,
            dividerLine=wash(base.dividerLine,0.15f), outline=wash(base.outline,0.16f),
            disabledPrimaryButton=wash(base.background,0.24f), disabledOnPrimaryButton=base.onSurfaceVariantSummary,
            disabledPrimarySlider=wash(base.background,0.25f), sliderKeyPointForeground=primary,
            onSurfaceContainer=primary
        )
    }
}

// The starter and engine can live in separate processes. Only the settings page writes.
// Rename a tiny file in place so a reader can never see half of a selection.
class LauncherAppearance(host: ComponentActivity) {
    private val file = File(host.noBackupFilesDir, "launcher-appearance")
    var choice by mutableStateOf(read())
        private set
    var saveFailed by mutableStateOf(false)
        private set

    private fun read(): Appearance = try {
        val names = file.readText().split(',')
        Appearance(Brightness.entries.find { it.name == names.first() } ?: Brightness.System,
            Cover.entries.find { it.name == names.getOrNull(1) } ?: Cover.Auto,
            Style.entries.find { it.name == names.getOrNull(2) } ?: Style.Classic,
            names.getOrNull(3)?.toIntOrNull() ?: Style.Classic.accent.toArgb())
    } catch (_: IOException) { Appearance() }

    fun refresh() { if (!saveFailed) choice = read() }

    fun choose(value: Appearance) {
        choice = value
        saveFailed = try {
            val temp = File(file.parentFile, file.name + ".new")
            temp.writeText(listOf(value.mode.name, value.cover.name, value.style.name, value.custom).joinToString(","))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            false
        } catch (_: IOException) { true }
    }
}

val LocalAppearance = staticCompositionLocalOf<LauncherAppearance> { error("LauncherTheme missing") }

@Composable
fun LauncherTheme(host: ComponentActivity, content: @Composable () -> Unit) {
    val appearance = remember(host) { LauncherAppearance(host) }
    DisposableEffect(host) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) appearance.refresh()
        }
        host.lifecycle.addObserver(observer)
        onDispose { host.lifecycle.removeObserver(observer) }
    }
    val dark = when (appearance.choice.mode) {
        Brightness.System -> isSystemInDarkTheme()
        Brightness.Light -> false
        Brightness.Dark -> true
    }
    val choice = appearance.choice
    val scheme = remember(choice.style, choice.custom, dark) { choice.scheme(dark) }
    CompositionLocalProvider(LocalAppearance provides appearance) {
        NexioTheme(isDark = dark, colorScheme = scheme, isDynamicColor = choice.style != Style.Classic) {
            LauncherBarColors(host)
            content()
        }
    }
}
