package cn.songxu.download

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.motion.OOBE_HOME_FADE_MILLIS
import com.haooz.nexioui.motion.OobeCubicOutEasing
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioDarkColorScheme
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun JourneyArt(playing: Boolean, online: Boolean = true) {
    val cache=LocalContext.current.cacheDir
    val dir=remember(cache) { File(cache, "verity-art-v1") }
    val choice = LocalAppearance.current.choice
    val first = choice.scene(NexioTheme.isDark)
    val cycle = playing && choice.cover == Cover.Auto
    var loading by remember(dir,online,first) { mutableStateOf(online) }
    val cover by produceState<ImageBitmap?>(null,dir,online,first) {
        value = null
        ArtStore.load(dir,first,online) { value=it }
        loading=false
    }
    val cabin by produceState<ImageBitmap?>(null,dir,online,cycle,first) {
        value = null
        if (cycle) {
            // Give the first preview a head start on weak connections.
            delay(650)
            ArtStore.load(dir,1-first,online) { value=it }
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
            .background(NexioDarkColorScheme.background)) {
            Crossfade(picture,
                modifier=Modifier.matchParentSize(),
                animationSpec=tween(OOBE_HOME_FADE_MILLIS, easing=OobeCubicOutEasing),
                label="Verity") { art ->
                if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale=ContentScale.Crop)
                else if (loading) Box(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(0.45f), null)
                }
            }
            NexioText("Verity", modifier=Modifier.align(Alignment.BottomStart).padding(20.dp),
                style=NexioTheme.textStyles.title1, color=NexioDarkColorScheme.onBackground)
        }
    }
}
