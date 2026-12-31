package cn.songxu.download

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import android.view.ViewTreeObserver
import android.os.SystemClock
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.motion.OOBE_HOME_FADE_MILLIS
import com.haooz.nexioui.motion.OobeCubicOutEasing
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioDarkColorScheme
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.nexioui.progressindicator.LinearProgressIndicator

@Composable
fun JourneyArt(playing: Boolean, online: Boolean = true) {
    if (ArtStore.playing.value) return
    val context=LocalContext.current.applicationContext
    val choice = LocalAppearance.current.choice
    val custom = rememberSkinImage(choice.activeBanner)
    val first = choice.scene(playing)
    val main by key(first) { ArtStore.scene(first).collectAsState() }
    val picture=custom ?: main.image
    val loading=main.loading
    // Bridge the two processes with the verified local cache. Never hold a frame for a network request.
    val view = LocalView.current
    val waiting = !main.localReady && picture==null
    if (waiting) DisposableEffect(view) {
        val observer = view.viewTreeObserver
        val deadline = SystemClock.uptimeMillis()+120L
        val gate = ViewTreeObserver.OnPreDrawListener { SystemClock.uptimeMillis() >= deadline }
        observer.addOnPreDrawListener(gate)
        onDispose {
            if (observer.isAlive) observer.removeOnPreDrawListener(gate)
            else view.viewTreeObserver.removeOnPreDrawListener(gate)
            view.postInvalidateOnAnimation()
        }
    }
    LaunchedEffect(context,first,online,custom,choice.activeBanner) {
        if (choice.activeBanner.isNotEmpty() && custom == null) kotlinx.coroutines.delay(180)
        if (custom == null) ArtStore.request(context,first,online)
    }
    Card(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(max=310.dp).aspectRatio(1.5f)
            .background(if (picture==null) NexioTheme.colorScheme.surface else NexioDarkColorScheme.background)) {
            // Only crossfade between real pictures, never from a blank placeholder on re-entry.
            if (picture!=null) Crossfade(picture,
                modifier=Modifier.matchParentSize(),
                animationSpec=tween(OOBE_HOME_FADE_MILLIS, easing=OobeCubicOutEasing),
                label="Verity") { art ->
                Image(art, null, Modifier.fillMaxSize(), contentScale=ContentScale.Crop)
            } else if (loading) Box(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
                LinearProgressIndicator(Modifier.fillMaxWidth(0.45f), null)
            }
            if (custom != null) Box(Modifier.matchParentSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Transparent,
                    0.54f to androidx.compose.ui.graphics.Color.Transparent, 1f to NexioDarkColorScheme.background.copy(alpha=0.7f))))
            NexioText("嵩序黄豆", modifier=Modifier.align(Alignment.BottomStart).padding(20.dp),
                style=NexioTheme.textStyles.title1, color=if (picture==null) NexioTheme.colorScheme.onSurface else NexioDarkColorScheme.onBackground)
        }
    }
}
