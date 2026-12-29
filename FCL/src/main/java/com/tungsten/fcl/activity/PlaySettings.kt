package com.tungsten.fcl.activity

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme

internal enum class PlayPage(val title: String, val parent: PlayPage? = null) {
    Home("Verity"), Roles("换个角色", Home), Settings("Verity 设置", Home), Help("怎么玩", Home)
}

@Composable
internal fun PlaySettings(host: MainActivity) {
    val prefs = remember { host.getSharedPreferences("play_options", 0) }
    val colors = NexioTheme.colorScheme
    var chat by remember { mutableStateOf(prefs.getBoolean("local_chat", true)) }
    var called by remember { mutableStateOf(prefs.getBoolean("called", false)) }
    Card(Modifier.fillMaxWidth()) {
        SwitchPreference(title="和 Verity 聊天", summary="使用本机台词，不用联网，不限次数。",
            checked=chat, onCheckedChange={ chat=it; prefs.edit().putBoolean("local_chat",it).apply() })
        if (chat) SwitchPreference(title="叫名字才回复", summary="开启后，消息里要带上 Verity。",
            checked=called, onCheckedChange={ called=it; prefs.edit().putBoolean("called", it).apply() })
    }
    if (chat) {
        NexioText("说话风格",style=NexioTheme.textStyles.title3,color=colors.onBackground)
        val labels = listOf("原本的性格", "温柔", "活泼")
        val tips = listOf("按 Verity 自己的习惯说话", "轻声细语，耐心陪你", "语气轻快，喜欢开玩笑")
        var selected by remember { mutableIntStateOf(prefs.getInt("tone", 0)) }
        Card(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label ->
                BasicComponent(title=label, summary=tips[i], onClick={
                    selected=i
                    prefs.edit().putInt("tone", i).apply()
                }, endActions={
                    if (selected == i) Image(NexioIcons.Ok, "已选择", Modifier.size(24.dp), colorFilter=ColorFilter.tint(colors.primary))
                })
            }
        }
    }
    NexioText("自动保存，下次进入游戏时生效。", style=NexioTheme.textStyles.body2, color=colors.onSurfaceVariantSummary)
}
