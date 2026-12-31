package com.tungsten.fcl.activity

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*

internal enum class PlayPage(val title: String, val parent: PlayPage? = null) {
    Home("首页"), Help("怎么玩"), Settings("设置"), Mine("我的"),
    Friends("好友联机", Home), Roles("换个角色", Home), Progress("游戏准备", Home),
    Themes("主题与皮肤", Settings), Chat("Verity 对话", Settings), Updates("软件更新", Settings),
    Notices("开源声明", Help), Feedback("问题反馈", Mine), Tickets("我的反馈", Mine);

    val tab get() = parent ?: this
}

private val tabs = PlayPage.entries.filter { it.parent == null }

// Each tab is a root. Only an actual detail screen has a back destination.
internal class LauncherNavigation {
    var current by mutableStateOf(PlayPage.Home)
        private set

    fun restore(name: String?) {
        current = PlayPage.entries.firstOrNull { it.name == name && it != PlayPage.Progress } ?: PlayPage.Home
    }
    fun select(tab: PlayPage) {
        if (tab.parent == null) current = tab
    }
    fun open(detail: PlayPage) {
        if (detail.parent == current) current = detail
    }
    fun prepareGame() {
        if (current == PlayPage.Home || current == PlayPage.Friends) current = PlayPage.Progress
    }
    fun back() {
        current.parent?.let { current = it }
    }
}

@Composable
internal fun LauncherTabs(tab: PlayPage, onTab: (PlayPage) -> Unit) {
    // One source of truth for the icon, fill, label, semantics and tap target.
    val colors=NexioTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.Center) {
        Row(Modifier.widthIn(max=416.dp).fillMaxWidth(.84f)
            .background(colors.onBackground.copy(alpha=.065f), CircleShape)
            .padding(4.dp).selectableGroup()) {
            tabs.forEach { page ->
                val active=page==tab
                val icon=when(page) {
                    PlayPage.Home -> NexioIcons.Home
                    PlayPage.Help -> NexioIcons.Help
                    PlayPage.Settings -> NexioIcons.Settings
                    PlayPage.Mine -> NexioIcons.ContactsCircle
                    else -> error("Unknown tab")
                }
                val ink=if(active) colors.onPrimary else colors.onBackground.copy(alpha=.77f)
                Button({onTab(page)},Modifier.weight(1f).semantics { selected=active },
                    minHeight=48.dp,minWidth=0.dp,cornerRadius=32.dp,
                    insideMargin=PaddingValues(vertical=4.dp),
                    colors=ButtonDefaults.buttonColors(color=if(active) colors.primary else Color.Transparent,contentColor=ink)) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Image(icon,null,Modifier.size(22.dp),colorFilter=ColorFilter.tint(ink))
                        NexioText(page.title, color=ink,
                            style=NexioTheme.textStyles.footnote1.copy(fontSize=11.sp,lineHeight=15.sp),
                            fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
