package cn.songxu.download

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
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

@Composable
fun LauncherBarColors(host: Activity) {
    val light = !isSystemInDarkTheme()
    val background = NexioTheme.colorScheme.background.toArgb()
    SideEffect {
        val window = host.window
        window.statusBarColor = background
        window.navigationBarColor = background
        window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
