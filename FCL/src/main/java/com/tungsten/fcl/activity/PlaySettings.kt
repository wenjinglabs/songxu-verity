package com.tungsten.fcl.activity

import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.saveable.rememberSaveable
import com.haooz.nexioui.colorpalette.ColorPalette
import com.haooz.nexioui.segmentedcontrol.SegmentedControl
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import cn.songxu.download.*
import com.tungsten.fcl.setting.VerityControls
import com.tungsten.fcl.setting.Profiles
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.button.FlatTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme

@Composable
internal fun AppearancePicker(
    labels: List<String>,
    shortLabels: List<String>,
    selected: Int,
    select: (Int) -> Unit
) {
    // Nexio uses equal slots and a single line at 14sp. Scale the glyph, not the entire string.
    val labelSize = NexioTheme.textStyles.body2.fontSize
    val glyph = with(LocalDensity.current) { labelSize.toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val slot = (maxWidth - 8.dp) / labels.size
        val compact = slot < glyph * labels.maxOf { it.length } + 24.dp
        val currentSelect by rememberUpdatedState(select)
        LauncherGlass { backdrop ->
            SegmentedControl(
                options = if (compact) shortLabels else labels,
                selectedIndex = selected,
                onSelect = { currentSelect(it) },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun CoverPicker() {
    val prefs = LocalAppearance.current
    val choice = prefs.choice
    val album = if (choice.bannerFile.isNotEmpty()) listOf("相册") else emptyList()
    AppearancePicker(
        labels = Cover.entries.map { it.label } + album,
        shortLabels = listOf("自动", "湖边", "书中") + album,
        selected = if (choice.activeBanner.isNotEmpty()) Cover.entries.size else choice.cover.ordinal
    ) { index ->
        val cover = Cover.entries.getOrNull(index)
        if (cover != null) prefs.choose(prefs.choice.copy(cover = cover, useAlbum = false))
        else if (album.isNotEmpty() && index == Cover.entries.size) prefs.choose(prefs.choice.copy(useAlbum = true))
    }
}

@Composable
private fun BrightnessPicker() {
    val prefs = LocalAppearance.current
    AppearancePicker(
        labels = Brightness.entries.map { it.label },
        shortLabels = listOf("系统", "浅色", "深色"),
        selected = prefs.choice.mode.ordinal
    ) { index -> prefs.choose(prefs.choice.copy(mode = Brightness.entries[index])) }
}

@Composable
internal fun ThemeSettings() {
    val prefs = LocalAppearance.current
    val choice = prefs.choice
    val colors = NexioTheme.colorScheme
    val dark = NexioTheme.isDark
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableIntStateOf(choice.custom) }
    JourneyArt(false)
    CoverPicker()
    BrightnessPicker()
    SkinOptions()
    NexioText("主题颜色", style=NexioTheme.textStyles.title3, color=colors.onBackground)
    Card(Modifier.fillMaxWidth()) {
        Style.entries.forEach { style ->
            val swatch = remember(style, dark, choice.custom) {
                choice.copy(style=style).scheme(dark).primary
            }
            BasicComponent(title=style.label, startAction={
                Image(NexioIcons.Theme, null, Modifier.size(26.dp), colorFilter=ColorFilter.tint(swatch))
            }, onClick={
                if (style == Style.Custom) {
                    draft = prefs.choice.custom
                    editing = true
                } else {
                    prefs.choose(prefs.choice.copy(style=style))
                }
            }, endActions={
                if (choice.style == style) Image(NexioIcons.Ok, "已选择", Modifier.size(24.dp),
                    colorFilter=ColorFilter.tint(colors.primary))
            })
        }
    }
    if (editing) OverlayDialog(show=true, title="自选颜色", onDismissRequest={ editing=false }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(16.dp)) {
            ColorPalette(color=Color(draft), onColorChanged={ draft=it.toArgb() }, modifier=Modifier.fillMaxWidth())
            val selected = choice.copy(style=Style.Custom, custom=draft)
            val preview = remember(draft, dark) { selected.scheme(dark) }
            Button({
                prefs.choose(selected)
                editing=false
            }, Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColorsPrimary(
                color=preview.primary, contentColor=preview.onPrimary)) { NexioText("使用这个颜色") }
            FlatTextButton("取消", { editing=false }, Modifier.fillMaxWidth(), textColor=colors.primary)
        }
    }
    if (prefs.saveFailed) NexioText("没有保存成功，请腾出手机空间再选一次。", color=colors.error)
    FlatTextButton("恢复默认主题", { prefs.choose(Appearance()) }, Modifier.fillMaxWidth(), textColor=colors.primary)
}

@Composable
private fun RendererPreference(host:MainActivity) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(MobileGl.mode(host)) }
    ArrowPreference(title="游戏渲染器",summary=MobileGl.note(host).ifEmpty {
        if(selected==MobileGl.Mode.DEFAULT) "默认 · 使用原有设置" else selected.label+" · 下次进游戏生效"
    },onClick={ expanded=true })
    if(!expanded) return
    val device=remember(host) { MobileGl.device(host) }
    var gpu by remember { mutableStateOf("正在识别 GPU…") }
    LaunchedEffect(host) { gpu=withContext(Dispatchers.IO) { MobileGl.gpu() } }
    val colors=NexioTheme.colorScheme
    val size=String.format(java.util.Locale.ROOT,"%.1f",MobileGlParts.DOWNLOAD/1e6)
    OverlayDialog(show=true,title="游戏渲染器",onDismissRequest={ expanded=false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            NexioText(gpu,style=NexioTheme.textStyles.body2,color=colors.onSurface)
            for(mode in MobileGl.Mode.values()) {
                val supported=device.supports(mode)
                val summary=when {
                    !supported -> "设备未报告支持此接口"
                    mode==MobileGl.Mode.DEFAULT -> "沿用当前配置，无需下载"
                    mode==MobileGl.Mode.GLES -> "Espryt · 建议先试这一项"
                    else -> "Magma · 使用系统 Vulkan 驱动"
                }
                BasicComponent(title=mode.label,summary=summary,onClick=if(!supported) null else ({
                    selected=mode
                    MobileGl.choose(host,mode)
                    expanded=false
                }),endActions={
                    if(selected==mode) Image(NexioIcons.Ok,"已选择",Modifier.size(24.dp),
                        colorFilter=ColorFilter.tint(colors.primary))
                })
            }
            val info=if(MobileGl.hasFile(host)) "两个模式共用已下载的核心。" else "首次使用 MobileGL 时下载约 ${size} MB。"
            NexioText(info+"下次进入游戏生效。若启动中断，再次打开应用时会恢复默认渲染器。",
                style=NexioTheme.textStyles.footnote1,color=colors.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun PlaySettings(host: MainActivity) {
    val prefs = remember { host.getSharedPreferences("play_options", 0) }
    val colors = NexioTheme.colorScheme
    val choice = LocalAppearance.current.choice
    var resolution by remember { mutableIntStateOf(PlayOptions.resolution(prefs.all)) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) OverlayDialog(show=true, title="游戏分辨率", onDismissRequest={ choosing=false }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            NexioText("下次进游戏生效，最高不超过屏幕分辨率。", style=NexioTheme.textStyles.footnote1)
            for ((height, label) in listOf(1080 to "清晰 · 默认", 720 to "均衡", 540 to "流畅")) {
                BasicComponent(title="${height}p　$label", onClick={
                    resolution=height
                    prefs.edit().putInt(PlayOptions.RESOLUTION, height).apply()
                    choosing=false
                }, endActions={
                    if (resolution == height) Image(NexioIcons.Ok, "已选择", Modifier.size(24.dp),
                        colorFilter=ColorFilter.tint(colors.primary))
                })
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        ArrowPreference(title="游戏分辨率", summary="${resolution}p · 下次进游戏生效",
            onClick={ choosing=true })
        RendererPreference(host)
        if (VerityControls.available) {
            var explore by remember {
                val original=Profiles.getSelectedProfile().getVersionSetting(VERITY_ID).controller
                mutableStateOf(VerityControls.selected(host,original))
            }
            SwitchPreference(title="黄豆探险键位",summary="摇杆向前推到底自动疾跑。关闭后用原来的键位，下次进游戏生效。",
                checked=explore, onCheckedChange={
                    explore=it
                    prefs.edit().putBoolean(VerityControls.OPTION, it).apply()
                })
        }
        var large by remember { mutableStateOf(prefs.getBoolean("large_gui",true)) }
        SwitchPreference(title="放大游戏界面", summary="菜单、聊天和物品栏一起放大，下次进游戏生效。",
            checked=large, onCheckedChange={ large=it; prefs.edit().putBoolean("large_gui",it).apply() })
        ArrowPreference(title="主题与皮肤", summary=choice.style.label + " · " + choice.mode.label + " · " + (if(choice.activeBanner.isEmpty()) choice.cover.label else "相册封面"),
            startAction={ Image(NexioIcons.Theme, null, Modifier.size(26.dp), colorFilter=ColorFilter.tint(colors.primary)) },
            onClick={ host.navigation.open(PlayPage.Themes) })
    }
    Card(Modifier.fillMaxWidth()) {
        ArrowPreference(title="Verity 对话",summary=if (prefs.getBoolean("local_chat",true)) "已开启" else "已关闭",
            onClick={ host.navigation.open(PlayPage.Chat) })
        ArrowPreference(title="软件更新",summary="版本信息与检查更新",
            onClick={ host.navigation.open(PlayPage.Updates) })
    }
}

@Composable
internal fun ChatSettings(host: MainActivity) {
    val prefs = remember { host.getSharedPreferences("play_options", 0) }
    val colors = NexioTheme.colorScheme
    var cloud by remember { mutableStateOf(prefs.getBoolean("cloud_chat_v1",false)) }
    var online by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        online=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CloudDialogue.available() }
    }
    var chat by remember { mutableStateOf(prefs.getBoolean("local_chat", true)) }
    var read by remember { mutableStateOf(prefs.getBoolean("read_aloud", true)) }
    var mic by remember { mutableStateOf(prefs.getBoolean("voice_button", true)) }
    var handsFree by remember { mutableStateOf(prefs.getBoolean("hands_free", false)) }
    DisposableEffect(prefs) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { p,key ->
            if(key=="hands_free") handsFree=p.getBoolean("hands_free",false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun setOption(key:String, value:Boolean) {
        val editor=prefs.edit().putBoolean(key,value)
        if(!value) editor.putBoolean("hands_free",false)
        editor.apply()
    }
    var called by remember { mutableStateOf(prefs.getBoolean("called", false)) }
    Card(Modifier.fillMaxWidth()) {
        SwitchPreference(title="和 Verity 聊天", summary="默认使用本机台词。AI 和语音参数由启动器管理。",
            checked=chat, onCheckedChange={
                chat=it
                if(!it) { cloud=false; prefs.edit().putBoolean("cloud_chat_v1",false).apply() }
                setOption("local_chat",it)
            })
        if (chat) {
            if (online==true || cloud) SwitchPreference(title="允许云端 AI 对话",
                summary="开启后，你发给黄豆的文字、语音转写、角色状态和最近四轮对话会经嵩序北京服务发送给模型服务商。录音不上传。关掉后只用本机台词。",
                checked=cloud, onCheckedChange={
                    cloud=it
                    prefs.edit().putBoolean("cloud_chat_v1",it).apply()
                })
            else BasicComponent(title="云端 AI 对话",summary=if(online==null) "正在检查服务…" else "暂不可用，继续使用本机台词。")
            SwitchPreference(title="游戏里显示语音按钮", summary="进入世界点「开麦」可开启免提，关闭这个按钮也会取消自动开麦。",
                checked=mic, onCheckedChange={ mic=it; setOption("voice_button",it) })
            if(mic && handsFree) SwitchPreference(title="进入世界自动开麦", summary="说完自动回复。关闭后可在游戏里点「开麦」重新开启。",
                checked=handsFree, onCheckedChange={ if(!it) setOption("hands_free",false) })
            SwitchPreference(title="播放 Verity 的声音", summary="准备好语音包后，黄豆会主动搭话，用英语说话并显示中文字幕。",
                checked=read, onCheckedChange={ read=it; prefs.edit().putBoolean("read_aloud",it).apply() })
        }
        if (chat) SwitchPreference(title="叫名字才回复", summary="免提时先说「黄豆」，打字聊天时带上 Verity。",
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
