package com.tungsten.fcl.activity

import androidx.lifecycle.repeatOnLifecycle
import cn.songxu.download.Transfer
import cn.songxu.download.DownloadStatus
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.haooz.nexioui.motion.OOBE_HOME_FADE_MILLIS
import com.haooz.nexioui.motion.OobeCubicOutEasing
import com.haooz.nexioui.motion.CUSTOMIZE_COVER_FADE_MILLIS
import com.haooz.nexioui.motion.SecondaryPageExitEasing
import android.content.Intent
import android.net.Uri
import com.tungsten.fcl.BuildConfig
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.ColorFilter
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.overlaydialog.OverlayDialog
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.nexioui.scaffold.Scaffold
import com.tungsten.fcl.setting.*
import com.tungsten.fclcore.task.*
import kotlinx.coroutines.*
import androidx.compose.ui.Alignment

internal data class LaunchNotice(val title: String, val message: String,
    val actions: List<Pair<String, () -> Unit>>, val dismiss: () -> Unit)

// Game libraries arrive concurrently and the full list is discovered in stages.
// Show a single named file when no aggregate asset plan is active.
internal class GameProgress(private val job: Transfer) : TaskListener() {
    private val files = java.util.concurrent.ConcurrentHashMap.newKeySet<FileDownloadTask>()
    init {
        job.focus = java.util.function.Supplier {
            val task = files.filter { it.totalBytes > 0 && it.downloadedBytes < it.totalBytes }
                .maxByOrNull { it.totalBytes } ?: return@Supplier null
            val name = task.file.name
            val title = when {
                name.contains("forge", true) -> "下载模组加载器"
                name.contains("minecraft", true) || name.startsWith("Verity-") -> "下载游戏本体"
                name.endsWith(".jar") -> "下载游戏运行库"
                else -> "下载游戏文件"
            }
            Transfer.FileProgress("$title · ${name.take(24)}",task.downloadedBytes,task.totalBytes)
        }
    }
    override fun onRunning(task: Task<*>) {
        if (task is FileDownloadTask) files.add(task)
    }
    override fun onFinished(task: Task<*>) {
        if (task is FileDownloadTask) {
            files.remove(task)
            if (task.file.isFile) job.file(task.file.name)
        }
    }
}

internal const val VERITY_ID = PlayPerformance.VERSION

private const val TABS = "tabs"

// Both surfaces cover the window. Move all chrome with its page, including during a back gesture.
private fun detailMotion(back: Boolean): ContentTransform {
    val easing = if (back) SecondaryPageExitEasing else OobeCubicOutEasing
    return slideInHorizontally(tween(OOBE_HOME_FADE_MILLIS, easing=easing)) { if (back) -it else it } togetherWith
        slideOutHorizontally(tween(OOBE_HOME_FADE_MILLIS, easing=easing)) { if (back) it else -it }
}

@Composable
internal fun VerityHome(host: MainActivity, play: () -> Unit) {
    val profile = Profiles.getSelectedProfile()
    val repo = profile.repository
    fun installed(): Boolean = repo.hasVersion(VERITY_ID) &&
        repo.getVersion(VERITY_ID).patches.any { it.id=="forge" && it.version=="47.3.19" }
    var account by remember { mutableStateOf(Accounts.getSelectedAccount()?.character.orEmpty()) }
    var nickname by rememberSaveable { mutableStateOf(if (account.isBlank()) PlayerNames.next("") else "") }
    val validName by remember { derivedStateOf {
        nickname.isBlank() || nickname.matches(Regex("[A-Za-z0-9_]{3,16}"))
    } }
    var ready by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }
    var deferred by remember { mutableStateOf(false) }
    fun stage(name: String): Transfer {
        return Transfer.begin(name).also { transfer=it }
    }
    DisposableEffect(Unit) { onDispose { transfer?.stop() } }
    // If the player switches tabs and the foreground service was unavailable,
    // a paused/offline worker must still notice network restoration.
    val nav = host.navigation
    val pending = transfer ?: host.launchFiles
    LaunchedEffect(pending, nav.current) {
        if (pending != null && nav.current != PlayPage.Progress) {
            val network = host.getSystemService(android.net.ConnectivityManager::class.java)
            while (pending.active) {
                val caps = network?.getNetworkCapabilities(network.activeNetwork)
                pending.networkAvailable(caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)==true)
                delay(1000)
            }
        }
    }
    var installing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    // NavDisplay retains entries. Read these as observable state in both the entry and its footer.
    val busy by remember(host) { derivedStateOf { installing || host.checkingLaunch || host.verityLaunch.isNotEmpty() } }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    LaunchedEffect(host) { host.updates.resume() }
    var preflight by remember { mutableStateOf(false) }
    DisposableEffect(busy) {
        host.preparing = busy
        view.keepScreenOn = busy
        onDispose { host.preparing=false; view.keepScreenOn=false }
    }
    LaunchedEffect(repo) {
        while (!repo.isLoaded || !Controllers.isInitialized()) delay(250)
        withContext(Dispatchers.IO) { MobileGl.recover(host) }
        VerityControls.prepare(host)
        ready = installed() && VerityMods.present(repo.getRunDirectory(VERITY_ID))
        loaded = true
        cn.songxu.download.EngineChannel.onHome(host,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE)
    }
    LaunchedEffect(busy,nav.current) {
        if (!busy && nav.current == PlayPage.Progress) nav.back()
    }
    val current = nav.current
    LaunchedEffect(host,busy) {
        if (!busy) host.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (isActive) {
                PageChannel.prefetch(host.applicationContext)
                delay(60_000)
            }
        }
    }
    val homeScroll = rememberScrollState()
    val helpScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val mineScroll = rememberScrollState()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var preflightJob by remember { mutableStateOf<Job?>(null) }
    fun startPlay(origin: PlayPage, plan: RoomPlan?) {
        if (nav.current != origin || busy || preflight || !loaded) return
        if (account.isBlank()) {
            if (!validName) return
            val name = nickname.ifBlank { PlayerNames.next("") }
            val entry = Accounts.getAccounts().firstOrNull { it.character.equals(name,true) }
                ?: Accounts.FACTORY_OFFLINE.create(null,name,null,null,null).also { Accounts.addAccount(it) }
            Accounts.setSelectedAccount(entry)
            account=entry.character
        }
        preflight=true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            preflightJob = coroutineContext.job
            try {
                if (!host.updates.beforePlay() || nav.current != origin) return@launch
            } finally {
                preflightJob = null
                preflight = false
            }
            if (plan?.provider==RoomProvider.SONGXU && !Premium.offer.available) {
                nav.open(PlayPage.Friends)
                return@launch
            }
            deferred=false
            installing=true
            status="正在读取游戏文件…"
            val room=plan
            host.friends?.guest?.clear()
            host.friends=room
            val graphics=MobileGl.mode(host)
            if (!ready || room!=null || (graphics!=MobileGl.Mode.DEFAULT && !MobileGl.hasFile(host))) {
                nav.prepareGame()
                host.fileDownloads.begin()
            }
            try {
                val graphicsJob=stage("检查渲染器")
                withContext(Dispatchers.IO) { MobileGl.prepare(host,graphics,graphicsJob) }
                graphicsJob.check()
                graphicsJob.finish()
                transfer=null
                if (room!=null) {
                    val session=stage("准备" + room.provider.label)
                    if (room.provider == RoomProvider.TERRA)
                        withContext(Dispatchers.IO) { RoomFiles.prepare(host,session) }
                    session.check()
                    session.phase("检查联机设置","",0,true)
                    RoomSession.validate(host,room)
                    session.check()
                    session.finish()
                }
                if (!installed()) {
                    val session=stage("下载游戏本体和运行库")
                    withContext(Dispatchers.IO) {
                        var attempt=0
                        while (!installed()) {
                            session.check()
                            val job=profile.getDependency().gameBuilder().name(VERITY_ID)
                                .gameVersion("1.20.1").version("forge","47.3.19").buildAsync().executor()
                            job.addTaskListener(GameProgress(session))
                            if (job.test()) { repo.refreshVersions(); break }
                            if (session.stopped) throw Transfer.Stopped()
                            val cause=job.exception ?: Exception("安装中断")
                            if (++attempt>3 || generateSequence<Throwable>(cause) { it.cause }.take(12)
                                .none { it is java.io.IOException && it.message?.contains("ENOSPC")!=true }) throw cause
                            session.checking=false
                            session.retry(attempt+1)
                        }
                    }
                }
                check(installed()) { "游戏还没有准备好，请继续下载。" }
                profile.selectedVersion=VERITY_ID
                val root=repo.getRunDirectory(VERITY_ID)
                val mods=stage("下载 Verity")
                status="正在检查模组…"
                withContext(Dispatchers.IO) {
                    VerityMods.prepare(root) {}
                    if (mods.stopped) throw Transfer.Stopped()
                    VerityMods.installDisplay(host, root)
                    val perf = PlayPerformance.read(host)
                    val screen = host.resources.displayMetrics
                    PlayOptions.managed(root,host.noBackupFilesDir)
                    PlayOptions.apply(root, host.filesDir, host.getSharedPreferences("play_options", 0).all,
                        minOf(screen.widthPixels, screen.heightPixels), perf.distance, perf.highRefresh)
                }
                ready=true
                mods.finish()
                transfer=null
                status="游戏已准备好"
                host.fileDownloads.end("游戏已准备好")
                host.fileDownloads.resumeWhenVisible()
                if (nav.current != PlayPage.Home && nav.current != PlayPage.Progress) {
                    status = ""
                    return@launch
                }
                status="正在准备对话…"
                val enabled=withContext(Dispatchers.IO) {
                    try {
                        ChatSession.prepare(host,root,account)
                        true
                    } catch (e: Exception) {
                        ChatSession.skip(root)
                        false
                    }
                }
                if (nav.current != PlayPage.Home && nav.current != PlayPage.Progress) {
                    status = ""
                    return@launch
                }
                if (room?.provider==RoomProvider.SONGXU && room.invitation!=null) {
                    status="正在确认嵩序房间…"
                    SongxuRoom.prepareGuest(host,room,account)
                    if (host.friends!==room || nav.current!=PlayPage.Progress) {
                        room.guest.clear()
                        status=""
                        return@launch
                    }
                }
                if (enabled) {
                    status=""
                    play()
                } else {
                    val close={ room?.guest?.clear(); host.launchNotice=null; Unit }
                    status="对话没能打开，可以重试。"
                    host.launchNotice=LaunchNotice("对话暂时不可用","可以先进入游戏，下次再试。",
                        listOf("先玩游戏" to { host.launchNotice=null; status=""; play() }, "返回" to close),close)
                }
            } catch(e:RoomFailure) {
                room?.guest?.clear()
                cn.songxu.download.Support.event("room_error","prepare_"+e.stage,e)
                status=e.reason
                if (room?.provider==RoomProvider.SONGXU && room.invitation!=null &&
                    nav.current==PlayPage.Progress) {
                    nav.back()
                    nav.open(PlayPage.Friends)
                    status=""
                    val dismiss={ host.launchNotice=null; Unit }
                    host.launchNotice=LaunchNotice("未能加入嵩序房间",e.reason,listOf(
                        "重新连接" to { dismiss(); startPlay(PlayPage.Friends,room) },
                        "返回检查联机码" to dismiss),dismiss)
                }
                host.fileDownloads.end()
            } catch (e: Transfer.Stopped) {
                deferred=true
                status="进度已保存，可以稍后继续。"
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                cn.songxu.download.Support.event("launch_error","prepare",e)
                android.util.Log.e("Verity","Game preparation failed",e)
                status=playerMessage(e)
                host.fileDownloads.end("游戏准备中断，点这里重试")
            }
            finally { host.fileDownloads.end(); transfer?.finish(); transfer=null; installing=false }
        }
    }
    cn.songxu.download.LauncherTheme(host) {
        val styles = NexioTheme.textStyles
        val colors = NexioTheme.colorScheme
        if (!busy && host.launchNotice == null)
            host.updates.Dialog()
        host.launchNotice?.let { notice ->
            OverlayDialog(show=true,title=notice.title,onDismissRequest={notice.dismiss()}) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    NexioText(notice.message,style=styles.body2,color=colors.onSurface)
                    notice.actions.forEach { (name,action) ->
                        Button(action,Modifier.fillMaxWidth()) { NexioText(name) }
                    }
                }
            }
        }
        val pageContent: @Composable (PlayPage) -> Unit = { page ->
            val scroll = when (page) {
                PlayPage.Home -> homeScroll
                PlayPage.Help -> helpScroll
                PlayPage.Settings -> settingsScroll
                PlayPage.Mine -> mineScroll
                else -> rememberScrollState()
            }
            Column(Modifier.fillMaxSize().background(colors.background).padding(horizontal=18.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) screen@{
                page.parent?.let { parent ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        FlatIconButton(onClick={
                            focus.clearFocus(force=true)
                            if (nav.current == page) nav.back()
                        }, modifier=Modifier.size(48.dp)) {
                            Image(NexioIcons.Back, "返回"+parent.title, Modifier.size(24.dp),
                                colorFilter=ColorFilter.tint(colors.onBackground))
                        }
                        val title = if (page == PlayPage.Progress) host.friends?.provider?.let { "准备" + it.label } else null
                        NexioText(title ?: page.title, style=styles.title3, color=colors.onBackground)
                    }
                }
                val layout=pageGate(host,page,current==page) ?: return@screen
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll),
                    verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    if (page.parent == null && page != PlayPage.Home) {
                        Spacer(Modifier.height(12.dp))
                        NexioText(page.title, style=styles.title1, color=colors.onBackground)
                    }
                    for ((index,row) in layout.rows.withIndex()) key(layout.revision,index) {
                        when (row[0]) {
                            "info" -> Card(Modifier.fillMaxWidth()) {
                                BasicComponent(title=row[1],summary=row[2])
                            }
                            "note" -> NexioText(row[1],style=styles.body2,color=colors.onSurfaceVariantSummary)
                            "slot" -> when (row[1]) {
                                "cover" -> cn.songxu.download.JourneyArt(false)
                                "pass" -> SongxuPremium(monthPass=true)
                                "identity" -> {
                                    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),
                                        verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                                        ProfileAvatar(cn.songxu.download.LocalAppearance.current.choice)
                                        Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                            NexioText(account.ifEmpty { nickname.ifBlank { "还没取名" } },
                                                style=styles.title2, color=colors.onBackground)
                                            NexioText(if (account.isEmpty()) "首次进入游戏时使用这个名字" else "当前游戏用户名",
                                                style=styles.body2, color=colors.onSurfaceVariantSummary)
                                        }
                                    }
                                }
                                "main" -> when (page) {
                                    PlayPage.Home -> {
                                        if (busy) Card(Modifier.fillMaxWidth()) {
                                            ArrowPreference(title="正在准备游戏",summary="查看进度",
                                                onClick={ nav.open(PlayPage.Progress) })
                                        }
                                        if (!busy && loaded) {
                                            host.updates.UpgradeNote()
                                            MobileGl.note(host).takeIf { it.isNotEmpty() }?.let {
                                                NexioText(it,style=styles.body2,color=colors.onBackground)
                                            }
                                        }
                                        if (Premium.offer!=Offer.trial) NexioText("Premium · "+Premium.offer.note,
                                            style=styles.body2,color=colors.onBackground)
                                        if (!busy && (status.isNotEmpty() || !loaded)) Column(Modifier.fillMaxWidth(),
                                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                            if (!loaded) {
                                                NexioText(host.verityLaunch.ifEmpty { status.ifEmpty { "读取角色和游戏文件…" } },style=styles.body1,color=colors.onBackground)
                                                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=12.dp),null)
                                            } else if (status.isNotEmpty()) {
                                                NexioText(status,color=if(deferred) colors.onSurfaceVariantSummary else colors.error)
                                            }
                                        }
                                        if (!busy && loaded) {
                                            if (account.isBlank()) {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically,
                                                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                                    TextField(value=nickname,onValueChange={nickname=it},label="游戏名字",
                                                        singleLine=true,maxLength=16,modifier=Modifier.weight(1f))
                                                    FlatTextButton("换一个", { nickname=PlayerNames.next(nickname) },
                                                        Modifier, textColor=colors.primary)
                                                }
                                                if (!validName) NexioText("请用 3 到 16 个英文字母、数字或下划线。",
                                                    style=styles.body2,color=colors.error)
                                            }
                                            Card(Modifier.fillMaxWidth()) {
                                                if (account.isNotBlank()) ArrowPreference(title=account,summary="切换角色",
                                                    startAction={Image(NexioIcons.ContactsCircle,null,Modifier.size(24.dp),colorFilter=ColorFilter.tint(colors.primary))},onClick={nav.open(PlayPage.Roles)})
                                                ArrowPreference(title="好友联机",summary=host.friends?.summary ?: "创建房间或输入邀请码",
                                                    onClick={ if (!preflight) nav.open(PlayPage.Friends) })
                                                if (host.getSharedPreferences("play_options", 0).getBoolean("local_chat",true))
                                                    BasicComponent(title="林间来信", summary="天黑了，记得带上灯。进了世界，打开聊天，和我说声「你好」吧。")
                                                else BasicComponent(title="入夜之前",summary="先找些木头做工作台，再搭一间能过夜的小屋。")
                                            }
                                            if (!ready) NexioText("首次下载建议用 Wi-Fi，中断后可以接着下。",style=styles.body2,color=colors.onBackground)
                                            NexioText("游戏含有突然出现的惊吓画面。",style=styles.footnote1,color=colors.onBackground)
                                        }
                                    }
                                    PlayPage.Progress -> {
                                        cn.songxu.download.JourneyArt(true)
                                        val session=transfer ?: host.launchFiles
                                        if (busy && session!=null) {
                                            DownloadStatus(session,"正在整理游戏文件…",
                                                onStop=if (installing) ({session.stop()}) else null)
                                        } else if (busy) {
                                            NexioText(host.verityLaunch.ifEmpty { if (host.checkingLaunch) "正在检查游戏版本…" else status.ifEmpty { "正在准备游戏…" } },
                                                style=styles.body1,color=colors.onBackground)
                                            LinearProgressIndicator(Modifier.fillMaxWidth(),null)
                                        }
                                    }
                                    PlayPage.Roles -> {
                                        var name by remember { mutableStateOf("") }
                                        if (Accounts.getAccounts().isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                                            for (entry in Accounts.getAccounts().toList()) {
                                                ArrowPreference(title=entry.character,summary=if (entry==Accounts.getSelectedAccount()) "当前角色" else "切换角色",
                                                    onClick={Accounts.setSelectedAccount(entry); account=entry.character; nav.back()})
                                            }
                                        }
                                        TextField(value=name,onValueChange={name=it},label="新角色名",singleLine=true,maxLength=16,
                                            modifier=Modifier.fillMaxWidth())
                                        val valid = name.matches(Regex("[A-Za-z0-9_]{3,16}")) && Accounts.getAccounts().none { it.character.equals(name,true) }
                                        NexioText("用 3 到 16 个英文字母、数字或下划线，不能重名。",style=styles.body2,color=colors.onBackground)
                                        Button({
                                            if (valid) {
                                                val entry=Accounts.FACTORY_OFFLINE.create(null,name,null,null,null)
                                                Accounts.addAccount(entry)
                                                Accounts.setSelectedAccount(entry)
                                                account=entry.character
                                                nav.back()
                                            }
                                        },Modifier.fillMaxWidth(),enabled=valid,colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("创建并使用") }
                                    }
                                    PlayPage.Mine -> {
                                        Card(Modifier.fillMaxWidth()) {
                                            ArrowPreference(title="问题反馈",summary="描述问题、添加截图或管理诊断",onClick={nav.open(PlayPage.Feedback)})
                                            ArrowPreference(title="我的反馈",summary="查看进度和回复",onClick={nav.open(PlayPage.Tickets)})
                                        }
                                    }
                                    PlayPage.Friends -> when {
                                        !loaded -> {
                                            NexioText("正在读取角色…", color=colors.onBackground)
                                            LinearProgressIndicator(Modifier.fillMaxWidth(),null)
                                        }
                                        account.isBlank() && !validName -> {
                                            NexioText("请先在首页填写有效的游戏名字。",color=colors.onBackground)
                                            Button({nav.back()},Modifier.fillMaxWidth()){ NexioText("填写名字") }
                                        }
                                        else -> FriendsPage(host, preflight) { plan -> startPlay(PlayPage.Friends, plan) }
                                    }
                                    PlayPage.Feedback -> FeedbackPage(host)
                                    PlayPage.Tickets -> TicketList()
                                    PlayPage.Themes -> ThemeSettings()
                                    PlayPage.Settings -> PlaySettings(host)
                                    PlayPage.Chat -> ChatSettings(host)
                                    PlayPage.Updates -> {
                                        if (!busy) host.updates.ManualCheck()
                                        else NexioText("准备好游戏后可以检查更新。",style=styles.body2,color=colors.onSurfaceVariantSummary)
                                    }
                                    PlayPage.Help -> {
                                        Card(Modifier.fillMaxWidth()) {
                                            ArrowPreference(title="开源声明",summary="查看源码与反馈问题",
                                                onClick={nav.open(PlayPage.Notices)})
                                        }
                                    }
                                    PlayPage.Notices -> {
                                        val text = remember(host) {
                                            host.assets.open("NOTICE-verity.txt").bufferedReader().use {
                                                it.readText().replace("{version}", BuildConfig.VERSION_NAME)
                                            }
                                        }
                                        val close = { host.launchNotice = null }
                                            fun open(path: String) {
                                                try {
                                                    host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                                        "https://github.com/wenjinglabs/songxu-verity/" + path)))
                                                } catch (_: android.content.ActivityNotFoundException) {
                                                    host.launchNotice = LaunchNotice("未找到浏览器", "请用浏览器打开 github.com/wenjinglabs/songxu-verity", listOf("返回" to close), close)
                                                }
                                            }
                                        NexioText(text,style=styles.body2,color=colors.onBackground)
                                        Card(Modifier.fillMaxWidth()) {
                                            ArrowPreference(title="查看本版源码",onClick={open("tree/v"+BuildConfig.VERSION_NAME)})
                                            ArrowPreference(title="反馈问题",onClick={nav.select(PlayPage.Mine);nav.open(PlayPage.Feedback)})
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (page == PlayPage.Themes) {
                    Button({ nav.back() }, Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColorsPrimary()) {
                        NexioText("完成")
                    }
                } else if (page == PlayPage.Progress && host.verityLaunch.isNotEmpty()) {
                    Button({host.cancelLaunch?.invoke()},Modifier.fillMaxWidth()) { NexioText("取消启动") }
                } else if (page == PlayPage.Home && preflight) {
                    NexioText("正在检查更新…", style=styles.body2, color=colors.onBackground)
                    LinearProgressIndicator(Modifier.fillMaxWidth(),null)
                } else if (page == PlayPage.Home && !busy) {
                    Button(onClick={ startPlay(PlayPage.Home, host.friends) },modifier=Modifier.fillMaxWidth(),enabled=loaded && !busy && (account.isNotBlank() || validName),colors=ButtonDefaults.buttonColorsPrimary()) {
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalAlignment=Alignment.CenterVertically) {
                            if (loaded && !busy && validName && status.isEmpty())
                                Image(NexioIcons.Play,null,Modifier.size(20.dp),colorFilter=ColorFilter.tint(colors.onPrimary))
                            NexioText(when {
                            busy -> "准备中…"
                            !loaded -> "请稍等…"
                            deferred -> "继续下载"
                            status.isNotEmpty() -> if (host.friends!=null) "重试联机" else "再试一次"
                            host.friends!=null -> "开始联机"
                            else -> "开始游戏"
                            })
                        }
                    }
                }
            }
        }
        // Nexio hosts sheets above the complete window, outside the padded, scrolling page.
        Scaffold(modifier = Modifier.fillMaxSize(), containerColor = colors.background) { insets ->
            // The tabs share one Nav3 root. Only opening a detail pushes a destination.
            NavDisplay(
                backStack = if (current.parent == null) listOf(TABS) else listOf(TABS, current.name),
                onBack = { focus.clearFocus(force=true); nav.back() },
                modifier = Modifier.fillMaxSize().background(colors.background).padding(insets).consumeWindowInsets(insets)
                    .imePadding().padding(vertical=8.dp),
                transitionSpec = { detailMotion(false) },
                popTransitionSpec = { detailMotion(true) },
                predictivePopTransitionSpec = { detailMotion(true) },
                entryProvider = { destination ->
                    NavEntry(destination) { key ->
                        if (key == TABS) {
                            Column(Modifier.fillMaxSize().background(NexioTheme.colorScheme.background),
                                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                Crossfade(nav.current.tab, modifier=Modifier.fillMaxWidth().weight(1f),
                                    animationSpec=tween(CUSTOMIZE_COVER_FADE_MILLIS, easing=OobeCubicOutEasing),
                                    label="一级页面") { tab -> pageContent(tab) }
                                Box(Modifier.padding(horizontal=18.dp)) {
                                    LauncherTabs(nav.current.tab) { target ->
                                        focus.clearFocus(force=true)
                                        if (nav.current.parent != null) return@LauncherTabs
                                        if (nav.current != target) {
                                            if (preflight) preflightJob?.cancel()
                                            nav.select(target)
                                        } else if (target == PlayPage.Home) {
                                            scope.launch { homeScroll.scrollTo(0) }
                                        }
                                    }
                                }
                            }
                        } else pageContent(PlayPage.valueOf(key))
                    }
                }
            )
        }
    }
}

internal fun playerMessage(e: Throwable): String {
    val causes = generateSequence(e) { it.cause }.take(12).toList()
    return when {
        causes.any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true } ->
            "手机空间不足，腾出一些空间后再试。"
        causes.any { it is java.io.IOException } -> "下载没完成，请检查网络和手机剩余空间。"
        else -> "游戏没能打开，请再试一次。"
    }
}
