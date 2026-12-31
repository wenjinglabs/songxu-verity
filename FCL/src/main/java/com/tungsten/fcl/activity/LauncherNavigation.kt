package com.tungsten.fcl.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.haooz.nexioui.bottombar.BottomBar
import com.haooz.nexioui.bottombar.BottomBarItem
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.Contacts
import com.haooz.nexioui.icon.extended.GridView
import com.haooz.nexioui.icon.extended.Help
import com.haooz.nexioui.icon.extended.Settings
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.softglass.backdrop.GlassBackdrop
import com.haooz.softglass.backdrop.backdrops.layerBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberLayerBackdrop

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

// Glass must sample opaque pixels behind the control, never its own moving selector.
@Composable
internal fun LauncherGlass(content: @Composable (GlassBackdrop) -> Unit) {
    val surface = NexioTheme.colorScheme.background
    key(surface, NexioTheme.isDark) {
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxWidth()) {
            Spacer(Modifier.matchParentSize().layerBackdrop(backdrop, recordKey = surface).background(surface))
            content(backdrop)
        }
    }
}

@Composable
internal fun LauncherTabs(tab: PlayPage, onTab: (PlayPage) -> Unit) {
    val items = remember {
        tabs.map { page ->
            // Nexio 0.1.7 uses solid silhouettes for Home and ContactsCircle's person.
            val icon = when (page) {
                PlayPage.Home -> NexioIcons.Regular.GridView
                PlayPage.Help -> NexioIcons.Regular.Help
                PlayPage.Settings -> NexioIcons.Regular.Settings
                PlayPage.Mine -> NexioIcons.Regular.Contacts
                else -> error("Unexpected root page")
            }
            BottomBarItem(icon, page.title)
        }
    }
    // The library retains its gesture handler while a capsule is moving.
    val select by rememberUpdatedState(onTab)
    LauncherGlass { backdrop ->
        BottomBar(items = items, selectedIndex = tabs.indexOf(tab),
            onSelect = { index -> tabs.getOrNull(index)?.let(select) }, backdrop = backdrop)
    }
}
