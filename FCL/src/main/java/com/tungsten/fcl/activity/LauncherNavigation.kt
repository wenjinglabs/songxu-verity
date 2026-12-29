package com.tungsten.fcl.activity

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.haooz.nexioui.bottombar.BottomBar
import com.haooz.nexioui.bottombar.BottomBarItem
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.softglass.backdrop.backdrops.emptyBackdrop

internal enum class PlayPage(val title: String, val parent: PlayPage? = null) {
    Home("首页"), Help("怎么玩"), Settings("设置"), Mine("我的"),
    Friends("好友联机", Home), MineFriends("好友联机", Mine), Roles("换个角色", Home), Progress("游戏准备", Home),
    MineThemes("主题与皮肤", Mine), Themes("主题与皮肤", Settings), Chat("Verity 对话", Settings), Updates("软件更新", Settings),
    Notices("开源声明", Help);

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
    fun back() {
        current.parent?.let { current = it }
    }
}

@Composable
internal fun LauncherTabs(tab: PlayPage, onTab: (PlayPage) -> Unit) {
    val items = remember {
        tabs.map { page ->
            val icon = when (page) {
                PlayPage.Home -> NexioIcons.Home
                PlayPage.Help -> NexioIcons.Help
                PlayPage.Settings -> NexioIcons.Settings
                PlayPage.Mine -> NexioIcons.ContactsCircle
                else -> error("Unknown tab")
            }
            BottomBarItem(icon, page.title, page.title)
        }
    }
    val latest by rememberUpdatedState(onTab)
    // Nexio 0.1.7 also uses the moving capsule to hit-test the next gesture.
    // Start at the committed slot, even if the user immediately taps back.
    val theme = com.haooz.nexioui.theme.NexioTheme.colorScheme
    key(tab, theme.background, theme.primary) {
        val backdrop = remember { emptyBackdrop() }
        BottomBar(items=items, selectedIndex=tabs.indexOf(tab),
            onSelect={ index -> tabs.getOrNull(index)?.let { latest(it) } },
            backdrop=backdrop, modifier=Modifier.fillMaxWidth())
    }
}
