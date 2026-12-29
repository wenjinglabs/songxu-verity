package cn.songxu.download

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffect
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.haooz.nexioui.theme.NexioTheme

// The Compose roots use safeDrawingPadding for cutouts and both forms of navigation.
fun showLauncherBars(host: Activity) {
    val window = host.window
    window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
}

private fun applyColors(host: Activity, background: Int, light: Boolean) {
    val window = host.window
    window.statusBarColor = background
    window.navigationBarColor = background
    window.isNavigationBarContrastEnforced = false
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}

// Called before setContentView, including when Android restores a launcher activity directly.
fun prepareLauncherWindow(host: ComponentActivity) {
    val choice = LauncherAppearance(host).choice
    val dark = when (choice.mode) {
        Brightness.System -> (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        Brightness.Light -> false
        Brightness.Dark -> true
    }
    val background = choice.scheme(dark).background.toArgb()
    host.window.setBackgroundDrawable(ColorDrawable(background))
    applyColors(host,background,!dark)
}

@Composable
fun LauncherBarColors(host: Activity) {
    val light = !NexioTheme.isDark
    val background = NexioTheme.colorScheme.background.toArgb()
    DisposableEffect(host,background) {
        host.window.setBackgroundDrawable(ColorDrawable(background))
        onDispose { }
    }
    SideEffect { applyColors(host,background,light) }
}
