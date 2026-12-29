package cn.songxu.download

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.motion.OOBE_HOME_FADE_MILLIS
import com.haooz.nexioui.motion.OobeCubicOutEasing
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioDarkColorScheme
import com.haooz.nexioui.theme.NexioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun JourneyArt(playing: Boolean, cover: ImageBitmap? = null) {
    val assets = LocalContext.current.assets
    val pictures by produceState<List<ImageBitmap>>(listOfNotNull(cover), assets, cover, playing) {
        value = withContext(Dispatchers.IO) {
            fun read(name: String) = runCatching {
                assets.open("verity-$name.webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
            if (playing) listOfNotNull(read("cabin"), cover ?: read("cover")) else listOfNotNull(cover ?: read("cover"))
        }
    }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing, pictures.size) {
        if (playing && pictures.size > 1) while (true) {
            delay(6500)
            withFrameNanos { index = 1 - index }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(max=310.dp).aspectRatio(1.5f)
            .background(NexioDarkColorScheme.background)) {
            Crossfade(if (playing) pictures.getOrNull(index) else cover ?: pictures.lastOrNull(),
                modifier=Modifier.matchParentSize(),
                animationSpec=tween(OOBE_HOME_FADE_MILLIS, easing=OobeCubicOutEasing),
                label="Verity") { art ->
                if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale=ContentScale.Crop)
            }
            NexioText("Verity", modifier=Modifier.align(Alignment.BottomStart).padding(20.dp),
                style=NexioTheme.textStyles.title1, color=NexioDarkColorScheme.onBackground)
        }
    }
}
