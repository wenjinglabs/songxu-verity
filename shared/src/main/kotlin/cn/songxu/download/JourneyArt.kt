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
import kotlinx.coroutines.delay

@Composable
fun JourneyArt(playing: Boolean, online: Boolean = true) {
    val context=LocalContext.current.applicationContext
    val choice = LocalAppearance.current.choice
    val first = choice.scene(NexioTheme.isDark)
    val cycle = playing && choice.cover == Cover.Auto
    val main by key(first) { ArtStore.scene(first).collectAsState() }
    val other by key(1-first) { ArtStore.scene(1-first).collectAsState() }
    val cover=main.image
    val cabin=other.image
    val loading=main.loading
    // Bridge the two processes with the verified local cache. Never hold a frame for a network request.
    val view = LocalView.current
    val waiting = !main.localReady && cover==null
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
    LaunchedEffect(context,first,online) { ArtStore.request(context,first,online) }
    LaunchedEffect(context,first,cycle,online) {
        if (cycle) {
            delay(650)
            ArtStore.request(context,1-first,online)
        }
    }
    var alternate by remember { mutableStateOf(false) }
    val rotating=cycle && cover!=null && cabin!=null
    LaunchedEffect(rotating) {
        alternate=false
        if (rotating) while (true) {
            delay(6500)
            withFrameNanos { alternate=!alternate }
        }
    }
    val picture=if (rotating && alternate) cabin else cover ?: cabin.takeIf { cycle }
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
            NexioText("Verity", modifier=Modifier.align(Alignment.BottomStart).padding(20.dp),
                style=NexioTheme.textStyles.title1, color=if (picture==null) NexioTheme.colorScheme.onSurface else NexioDarkColorScheme.onBackground)
        }
    }
}
