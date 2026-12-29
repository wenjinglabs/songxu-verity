package com.tungsten.fcl.activity

import cn.songxu.download.Transfer
import cn.songxu.download.DownloadStatus
import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.slider.Slider
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import com.tungsten.fcl.setting.*
import com.tungsten.fclcore.task.*
import kotlinx.coroutines.*
import androidx.compose.ui.Alignment
import java.util.zip.ZipFile

internal data class LaunchNotice(val title: String, val message: String,
    val actions: List<Pair<String, () -> Unit>>, val dismiss: () -> Unit)

internal const val VERITY_ID = "Verity-6.0.0"

@Composable
internal fun VerityHome(host: MainActivity, play: () -> Unit) {
    val profile = Profiles.getSelectedProfile()
    val repo = profile.repository
    fun installed(): Boolean = repo.hasVersion(VERITY_ID) &&
        repo.getVersion(VERITY_ID).patches.any { it.id=="forge" && it.version=="47.3.19" }
    var account by remember { mutableStateOf(Accounts.getSelectedAccount()?.character.orEmpty()) }
    var nickname by rememberSaveable { mutableStateOf(if (account.isBlank()) PlayerNames.next("") else "") }
    val validName = nickname.isBlank() || nickname.matches(Regex("[A-Za-z0-9_]{3,16}"))
    var ready by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }
    var deferred by remember { mutableStateOf(false) }
    fun stage(name: String): Transfer {
        return Transfer.begin(name).also { transfer=it }
    }
    DisposableEffect(Unit) { onDispose { transfer?.stop() } }
    var installing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val busy = installing || host.verityLaunch.isNotEmpty()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    LaunchedEffect(host) { host.updates.resume() }
    LaunchedEffect(busy) { if (busy) host.updates.dismiss() }
    DisposableEffect(busy) {
        host.preparing = busy
        view.keepScreenOn = busy
        onDispose { host.preparing=false; view.keepScreenOn=false }
    }
    LaunchedEffect(repo) {
        while (!repo.isLoaded || !Controllers.isInitialized()) delay(250)
        ready = installed() && VerityMods.present(repo.getRunDirectory(VERITY_ID))
        loaded = true
    }
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, ready) {
        if (ready) value = withContext(Dispatchers.IO) {
            runCatching {
                ZipFile(repo.getRunDirectory(VERITY_ID).resolve("mods/verity-6.0.0.jar")).use { zip ->
                    val entry = zip.getEntry("icon.png")
                    check(entry.size in 1..1000000)
                    zip.getInputStream(entry).use { BitmapFactory.decodeStream(it).asImageBitmap() }
                }
            }.getOrNull()
        }
    }
    NexioTheme(isDark = isSystemInDarkTheme()) {
        val styles = NexioTheme.textStyles
        val colors = NexioTheme.colorScheme
        if (!busy && host.launchNotice == null && (host.verityPage == 0 || host.verityPage == 2))
            host.updates.Dialog()
        host.launchNotice?.let { notice ->
            OverlayDialog(show=true,title=notice.title,onDismissRequest={notice.dismiss()}) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    NexioText(notice.message,style=styles.body2)
                    notice.actions.forEach { (name,action) ->
                        Button(action,Modifier.fillMaxWidth()) { NexioText(name) }
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()
            .padding(horizontal=20.dp,vertical=16.dp), verticalArrangement=Arrangement.spacedBy(16.dp)) {
            key(host.verityPage) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Spacer(Modifier.height(12.dp))
                    if (host.verityPage != 0) NexioText(when(host.verityPage){1 -> "换个角色";2 -> "设置";3 -> "怎么玩";else -> playSections[host.verityPage - 4]}, style=styles.title1)
                    when (host.verityPage) {
                        0 -> {
                            Column(Modifier.fillMaxWidth().padding(vertical=18.dp),
                                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                icon?.let { Image(it,"Verity",Modifier.size(110.dp)) }
                                NexioText("Verity",style=styles.title1)
                                val session=transfer
                                if (busy && session!=null) {
                                    DownloadStatus(session,status,onStop={ session.stop() })
                                } else if (busy) {
                                    NexioText(host.verityLaunch.ifEmpty { status },style=styles.body1)
                                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=12.dp),null)
                                } else if (status.isNotEmpty()) {
                                    NexioText(status,color=if(deferred) colors.onSurfaceVariantSummary else colors.error)
                                }
                            }
                            if (!busy) {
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
                                        startAction={Image(NexioIcons.ContactsCircle,null,Modifier.size(24.dp),colorFilter=ColorFilter.tint(colors.primary))},onClick={host.verityPage=1})
                                    ArrowPreference(title="怎么玩",startAction={Image(NexioIcons.HorizontalSplit,null,Modifier.size(24.dp),colorFilter=ColorFilter.tint(colors.primary))},onClick={host.verityPage=3})
                                    ArrowPreference(title="设置",startAction={Image(NexioIcons.Settings,null,Modifier.size(24.dp),colorFilter=ColorFilter.tint(colors.primary))},onClick={host.verityPage=2})
                                }
                                if (!ready) NexioText("第一次玩需要下载游戏文件，建议连上 Wi-Fi。中断后可以接着下。",style=styles.body2,color=colors.onSurfaceVariantSummary)
                                NexioText("游戏中有突然出现的惊吓画面。",style=styles.footnote1,color=colors.onSurfaceVariantSummary)
                            }
                        }
                        1 -> {
                            var name by remember { mutableStateOf("") }
                            if (Accounts.getAccounts().isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                                for (entry in Accounts.getAccounts().toList()) {
                                    ArrowPreference(title=entry.character,summary=if (entry==Accounts.getSelectedAccount()) "当前角色" else "切换角色",
                                        onClick={Accounts.setSelectedAccount(entry); account=entry.character; host.verityPage=0})
                                }
                            }
                            TextField(value=name,onValueChange={name=it},label="新角色名",singleLine=true,maxLength=16,
                                modifier=Modifier.fillMaxWidth())
                            val valid = name.matches(Regex("[A-Za-z0-9_]{3,16}")) && Accounts.getAccounts().none { it.character.equals(name,true) }
                            NexioText("用 3 到 16 个英文字母、数字或下划线，不能重名。",style=styles.body2)
                            Button({
                                if (valid) {
                                    val entry=Accounts.FACTORY_OFFLINE.create(null,name,null,null,null)
                                    Accounts.addAccount(entry)
                                    Accounts.setSelectedAccount(entry)
                                    account=entry.character
                                    host.verityPage=0
                                }
                            },Modifier.fillMaxWidth(),enabled=valid,colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("创建并使用") }
                        }
                        2, 4, 5, 6, 7 -> {
                            PlaySettings(host)
                            if (host.verityPage == 2) host.updates.ManualCheck()
                            if (host.verityPage == 6 && Controllers.getControllers().size > 1) {
                                val setting = if (repo.hasVersion(VERITY_ID)) profile.getVersionSetting(VERITY_ID) else profile.globalVersionSetting
                                var selected by remember { mutableStateOf(setting.controller) }
                                Card(Modifier.fillMaxWidth()) {
                                    for (layout in Controllers.getControllers().toList()) {
                                        ArrowPreference(title=layout.name,summary=if(layout.id==selected) "当前布局" else "使用此布局",
                                            onClick={setting.controller=layout.id; selected=layout.id})
                                    }
                                }
                            }
                        }
                        3 -> {
                            Card(Modifier.fillMaxWidth()) {
                                BasicComponent(title="第一次玩",summary="点「开始游戏」，等手机转成横屏。选「单人游戏」，再点「创建新的世界」。")
                                BasicComponent(title="继续玩",summary="打开「单人游戏」，选上次的世界。")
                                BasicComponent(title="移动和转身",summary="按左边的方向键移动，滑动屏幕转身。")
                                BasicComponent(title="怎么和 Verity 聊天？",summary="进入单人世界，点上方「聊天」，用「键盘」输入「你好」「天黑了怎么办」或「讲个故事」，点「确认」发送。")
                            }
                            FlatTextButton("开源声明", {
                                val close = { host.launchNotice = null }
                                val text = host.assets.open("NOTICE-verity.txt").bufferedReader().use {
                                    it.readText().replace("{version}", BuildConfig.VERSION_NAME)
                                }
                                fun open(path: String) {
                                    try {
                                        host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                            "https://github.com/wenjinglabs/songxu-verity/" + path)))
                                    } catch (_: android.content.ActivityNotFoundException) {
                                        host.launchNotice = LaunchNotice("未找到浏览器", "请用浏览器打开 github.com/wenjinglabs/songxu-verity", listOf("返回" to close), close)
                                    }
                                }
                                host.launchNotice = LaunchNotice("开源声明", text,
                                    listOf("查看本版源码" to { open("tree/v" + BuildConfig.VERSION_NAME) },
                                        "反馈问题" to { open("issues") }, "返回" to close), close)
                            }, Modifier.fillMaxWidth(), textColor=colors.primary)
                        }
                    }
                }
            }
            if (host.verityPage != 0) {
                val detail = host.verityPage >= 4
                Button({host.verityPage=if (detail) 2 else 0},Modifier.fillMaxWidth()) {
                    NexioText(if (detail) "返回设置" else "返回首页")
                }
            } else if (host.verityLaunch.isNotEmpty()) {
                Button({host.cancelLaunch?.invoke()},Modifier.fillMaxWidth()) { NexioText("取消启动") }
            } else if (!installing) {
                Button(onClick={
                    if (busy || !loaded) return@Button
                    if (account.isBlank()) {
                        if (!validName) return@Button
                        val name = nickname.ifBlank { PlayerNames.next("") }
                        val entry = Accounts.getAccounts().firstOrNull { it.character.equals(name,true) }
                            ?: Accounts.FACTORY_OFFLINE.create(null,name,null,null,null).also { Accounts.addAccount(it) }
                        Accounts.setSelectedAccount(entry)
                        account=entry.character
                    }
                    deferred=false
                    installing=true
                    status="正在准备游戏…"
                    scope.launch {
                        try {
                            if (!installed()) {
                                val session=stage("下载游戏文件")
                                withContext(Dispatchers.IO) {
                                    var attempt=0
                                    while (!installed()) {
                                        session.check()
                                        val job=profile.getDependency().gameBuilder().name(VERITY_ID)
                                            .gameVersion("1.20.1").version("forge","47.3.19").buildAsync().executor()
                                        job.addTaskListener(object: TaskListener(){
                                            override fun onRunning(task: Task<*>) {
                                                if (task.javaClass.name.contains("ForgeNewInstallTask")) {
                                                    status="正在安装游戏…"
                                                    session.checking=true
                                                }
                                            }
                                            override fun onFinished(task: Task<*>) {
                                                if (task is FileDownloadTask && task.file.isFile) session.file(task.file.name)
                                            }
                                        })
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
                                VerityMods.prepare(root) { if (it=="100%") mods.checking=true }
                                if (mods.stopped) throw Transfer.Stopped()
                                PlayOptions.apply(root, host.filesDir, host.getSharedPreferences("play_options", 0).all)
                            }
                            ready=true
                            mods.finish()
                            transfer=null
                            status="正在准备对话…"
                            val enabled=withContext(Dispatchers.IO) {
                                try {
                                    ChatSession.prepare(host,root)
                                    true
                                } catch (e: Exception) {
                                    runCatching { ChatSession.skip(root) }
                                    false
                                }
                            }
                            if (enabled) {
                                status=""
                                play()
                            } else {
                                val close={ host.launchNotice=null; Unit }
                                status="对话没能打开，可以重试。"
                                host.launchNotice=LaunchNotice("对话暂时不可用","可以先进入游戏，下次再试。",
                                    listOf("先玩游戏" to { close(); status=""; play() }, "返回" to close),close)
                            }
                        } catch (e: Transfer.Stopped) {
                            deferred=true
                            status="进度已保存，可以稍后继续。"
                        } catch(e: CancellationException) { throw e }
                        catch(e: Exception) {android.util.Log.e("Verity","Game preparation failed",e); status=playerMessage(e)}
                        finally { transfer?.finish(); transfer=null; installing=false }
                    }
                },modifier=Modifier.fillMaxWidth(),enabled=loaded && !busy && (account.isNotBlank() || validName),colors=ButtonDefaults.buttonColorsPrimary()) {
                    NexioText(when {
                        busy -> "准备中…"
                        !loaded -> "请稍等…"
                        deferred -> "继续下载"
                        status.isNotEmpty() -> "再试一次"
                        else -> "开始游戏"
                    })
                }
            }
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
