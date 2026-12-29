package com.tungsten.fcl.activity

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.slider.Slider
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import kotlin.math.roundToInt

internal enum class PlayPage(val title: String, val parent: PlayPage? = null) {
    Home("Verity"), Roles("换个角色", Home), Settings("设置", Home), Help("怎么玩", Home),
    Quality("画质", Settings), Speed("流畅度", Settings), Touch("触控操作", Settings), Chat("Verity 对话设置", Settings)
}

private val playSections = PlayPage.entries.filter { it.parent == PlayPage.Settings }

@Composable
internal fun PlaySettings(host: MainActivity, page: PlayPage) {
    val prefs = remember { host.getSharedPreferences("play_options", 0) }
    val colors = NexioTheme.colorScheme
    val quality = listOf("清爽", "标准", "精细")
    val speed = listOf("省电", "均衡", "更流畅")
    val tone = listOf("原本的性格", "温柔", "活泼")
    if (page == PlayPage.Settings) {
        val icons = listOf(NexioIcons.Photos, NexioIcons.Stopwatch, NexioIcons.HorizontalSplit, NexioIcons.Messages)
        val descriptions = listOf(
            quality[prefs.getInt("quality", 1)] + " · 调整能看多远、画面有多细致",
            speed[prefs.getInt("speed", 1)] + " · 选择更省电还是更顺滑",
            "转身速度、按键深浅和自动跳跃",
            "回复时机和说话风格"
        )
        Card(Modifier.fillMaxWidth()) {
            playSections.forEachIndexed { i, section ->
                ArrowPreference(title=section.title, summary=descriptions[i],
                    startAction={ Image(icons[i], null, Modifier.size(24.dp), colorFilter=ColorFilter.tint(colors.primary)) },
                    onClick={ host.openPage(section) })
            }
        }
        return
    }

    if (page == PlayPage.Touch) {
        var turn by remember { mutableIntStateOf(prefs.getInt("turn", 100)) }
        var opacity by remember { mutableIntStateOf(prefs.getInt("opacity", 100)) }
        var jump by remember { mutableStateOf(prefs.getBoolean("jump", false)) }
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(title="转身速度", summary="往右滑，转身更快", endActions={ NexioText("$turn%",color=colors.onSurface) })
            Slider(value=turn.toFloat(), valueRange=50f..200f, modifier=Modifier.fillMaxWidth().padding(16.dp),
                onValueChange={ turn=it.roundToInt(); prefs.edit().putInt("turn", turn).apply() })
            BasicComponent(title="按键深浅", summary="往左滑，按键变淡", endActions={ NexioText("$opacity%",color=colors.onSurface) })
            Slider(value=opacity.toFloat(), valueRange=30f..100f, modifier=Modifier.fillMaxWidth().padding(16.dp),
                onValueChange={ opacity=it.roundToInt(); prefs.edit().putInt("opacity", opacity).apply() })
            SwitchPreference(title="自动跳跃", summary="走到一格高的台阶前自动跳上去", checked=jump,
                onCheckedChange={ jump=it; prefs.edit().putBoolean("jump", it).apply() })
        }
    } else {
        if (page == PlayPage.Chat) {
            var chat by remember { mutableStateOf(prefs.getBoolean("local_chat", true)) }
            var called by remember { mutableStateOf(prefs.getBoolean("called", false)) }
            Card(Modifier.fillMaxWidth()) {
                SwitchPreference(title="本机对话",summary="用内置台词陪你聊天，不用联网，不限次数。",
                    checked=chat,onCheckedChange={ chat=it; prefs.edit().putBoolean("local_chat",it).apply() })
                SwitchPreference(title="叫名字才回复", summary="开启后，消息里要带上 Verity", checked=called,
                    onCheckedChange={ called=it; prefs.edit().putBoolean("called", it).apply() })
            }
            NexioText("说话风格",color=colors.onBackground)
        }
        val (name, labels, tips) = when (page) {
            PlayPage.Quality -> Triple("quality", quality, listOf("少显示一些远景和特效，适合容易卡顿的手机", "远景和特效适中，第一次玩推荐选这个", "看得更远，特效更丰富，手机可能更热"))
            PlayPage.Speed -> Triple("speed", speed, listOf("适合电量不多的时候", "日常玩推荐，兼顾流畅和续航", "转身时画面更顺滑，耗电也会增加"))
            else -> Triple("tone", tone, listOf("让 Verity 按自己的习惯说话", "说话轻柔，更有耐心", "语气轻快，喜欢开玩笑"))
        }
        var selected by remember { mutableIntStateOf(prefs.getInt(name, if (page == PlayPage.Chat) 0 else 1)) }
        Card(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label ->
                BasicComponent(title=label, summary=tips[i], onClick={
                    selected=i
                    prefs.edit().putInt(name, i).apply()
                }, endActions={
                    if (selected == i) Image(NexioIcons.Ok, "已选择", Modifier.size(24.dp), colorFilter=ColorFilter.tint(colors.primary))
                })
            }
        }
    }
    NexioText("自动保存，下次进入游戏时生效。", style=NexioTheme.textStyles.body2, color=colors.onSurfaceVariantSummary)
}
