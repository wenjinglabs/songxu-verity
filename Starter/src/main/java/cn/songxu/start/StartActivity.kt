package cn.songxu.start
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.nexioui.button.*
import com.haooz.nexioui.text.NexioText
import cn.songxu.download.EngineChannel
import cn.songxu.download.ComponentOffer
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import cn.songxu.download.Transfer
import cn.songxu.download.DownloadStatus

import android.os.Bundle
import android.os.Build
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import androidx.activity.ComponentActivity

class StartActivity: ComponentActivity() {
    private val downloads = cn.songxu.download.DownloadAccess(this)

    private fun installAndroid10() {
        if (!packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.provider", Engine.apk(this))
        startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cn.songxu.download.showLauncherBars(this)
        cn.songxu.download.prepareLauncherWindow(this)
        val host = this
        val totalMB = (EngineInfo.BYTES + 999999) / 1000000
        val updateBytes = Engine.updateBytes(host)
        val smaller = updateBytes < EngineInfo.BYTES
        val size = if (updateBytes < 1000000) "${(updateBytes+999)/1000} KB"
            else java.lang.String.format(java.util.Locale.ROOT,"%.1f MB",updateBytes / 1000000.0)
        val arm64 = "arm64-v8a" in Build.SUPPORTED_ABIS
        val prefs = getSharedPreferences("launcher", MODE_PRIVATE)
        setContentView(ComposeView(this).apply {
            setContent {
                cn.songxu.download.LauncherTheme(host) {
                    var accepted by remember { mutableStateOf(prefs.getInt("legal_agreement_version",0) >= 8) }
                    var forceFull by remember { mutableStateOf(false) }
                    var gating by remember { mutableStateOf(false) }
                    var approval by remember { mutableStateOf<ComponentOffer?>(null) }
                    var attempt by remember { mutableIntStateOf(0) }
                    var error by remember { mutableStateOf("") }
                    var task by remember { mutableStateOf<Transfer?>(null) }
                    DisposableEffect(Unit) { onDispose { task?.stop() } }
                    var android10Ready by remember { mutableStateOf(false) }
                    var canStart by remember { mutableStateOf(Engine.local(host) ||
                        getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false) }
                    Column(Modifier.fillMaxSize().background(NexioTheme.colorScheme.background)
                        .safeDrawingPadding().then(if (accepted) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal=18.dp,vertical=8.dp), verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        if (accepted) cn.songxu.download.JourneyArt(playing=false, online=arm64 && canStart)
                        else NexioText("嵩序黄豆", style=NexioTheme.textStyles.title1, color=NexioTheme.colorScheme.onBackground)
                        if (!arm64) {
                            NexioText("这台设备暂不支持嵩序黄豆，请换用 64 位 ARM 安卓手机。", color=NexioTheme.colorScheme.onBackground)
                        } else if (!accepted) {
                            var policy by remember { mutableStateOf(false) }
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                for ((index, title) in listOf("用户协议","隐私政策").withIndex()) {
                                    Button({ policy = index==1 }, Modifier.weight(1f),
                                        colors=if (policy==(index==1)) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) { NexioText(title) }
                                }
                            }
                            NexioText("第一次玩需要联网，存档会保存在这台手机上。", style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
                            key(policy) {
                                val doc = if(policy) "privacy.txt" else "eula.txt"
                                val text = remember { runCatching {
                                    assets.open("legal/zh/" + doc).bufferedReader().use {
                                        it.readText().replace("{version}", EngineInfo.VERSION)
                                    }
                                }.getOrNull() }
                                NexioText(text ?: "协议读取失败", Modifier.weight(1f).verticalScroll(rememberScrollState()), style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Button({ finish() }, Modifier.weight(1f)) { NexioText("退出") }
                                    if (text != null) Button({ prefs.edit().putInt("legal_agreement_version",8).apply(); accepted=true },
                                        Modifier.weight(2f),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("同意并继续") }
                                }
                            }
                        } else if (!canStart) {
                            NexioText("要使用当前网络下载吗？", style=NexioTheme.textStyles.title3, color=NexioTheme.colorScheme.onBackground)
                            NexioText(if (smaller) "可以沿用旧版文件，这次只需下载约 $size 的启动组件更新。"
                                else "启动组件约 $size，之后还要准备游戏文件。建议连接 Wi-Fi。", style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
                            Button({ canStart=true }, Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("继续下载") }
                            Button({ finish() }, Modifier.fillMaxWidth()) { NexioText("稍后再玩") }
                        } else {
                            LaunchedEffect(attempt) {
                                gating=false
                                keepScreenOn=true
                                val active=Transfer.begin("下载启动组件")
                                task=active
                                if (!Engine.local(host)) downloads.begin()
                                try {
                                    withContext(Dispatchers.IO) {
                                        check(prefs.edit().putInt("legal_agreement_version",8).commit())
                                        Engine.prepare(host, forceFull)
                                    }
                                    // Android blocks opening another screen behind an unrelated app.
                                    // Use that time to fetch the same runtime archive the next screen consumes.
                                    if (!downloads.visible && Build.VERSION.SDK_INT >= 30 &&
                                        !getDir("runtime",MODE_PRIVATE).resolve("java/jre17/.verity-ready").isFile) {
                                        val pack = Transfer.begin("下载游戏运行包")
                                        task = pack
                                        try {
                                            withContext(Dispatchers.IO) {
                                                cn.songxu.download.RuntimePack.fetch(host)
                                                pack.phase("打开游戏运行包","准备解压",0,true)
                                            }
                                        } catch (e: java.io.IOException) {
                                            // The runtime installer also has an upstream mirror.
                                            android.util.Log.w("Verity","Will resume the runtime in the launcher",e)
                                        }
                                    }
                                    downloads.end("启动组件已准备好")
                                    downloads.resumeWhenVisible()
                                    if (Build.VERSION.SDK_INT < 30) {
                                        android10Ready=true
                                    } else {
                                        gating=true
                                        EngineChannel.status.value=EngineChannel.State("正在检查启动组件…")
                                        val decision=withContext(Dispatchers.IO) {
                                            EngineChannel.beforeLaunch(host,EngineInfo.DIGEST,approval)
                                        }
                                        if (decision.mustWait) return@LaunchedEffect
                                        downloads.resumeWhenVisible()
                                        startActivity(Intent().setClassName(host,"com.tungsten.fcl.activity.SplashActivity")
                                            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
                                            android.app.ActivityOptions.makeCustomAnimation(host,0,0).toBundle())
                                        finish()
                                    }
                                } catch (e: Engine.FullRequired) {
                                    downloads.end()
                                    forceFull=true
                                    error="旧版文件无法复用。需要分项下载启动组件，约 $totalMB MB，建议连接 Wi-Fi。"
                                } catch (e: Transfer.Stopped) {
                                    finish()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    cn.songxu.download.Support.event("update_error","engine_prepare",e)
                                    downloads.end("下载中断，点这里继续")
                                    android.util.Log.e("Verity","Preparation interrupted",e)
                                    error=when {
                                        noBackupFilesDir.usableSpace < 220000000L -> "手机空间不足，腾出一些空间再试吧。"
                                        e is SecurityException -> "文件验证失败，请重新下载官方版本。"
                                        else -> "下载中断了。检查网络后可以接着下载。"
                                    }
                                } finally { task?.finish(); downloads.end(); keepScreenOn=false }
                            }
                            if (android10Ready) {
                                NexioText("再确认一次就好了", style=NexioTheme.textStyles.title3, color=NexioTheme.colorScheme.onBackground)
                                NexioText("安卓 10 需要由系统安装游戏组件。请允许安装后回到这里，再点一次下方按钮。",style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
                                Button({ runCatching { installAndroid10() }.onFailure { error="请在系统设置中允许安装应用。" } },
                                    Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("安装游戏组件") }
                                if (error.isNotEmpty()) NexioText(error, color=NexioTheme.colorScheme.error)
                            } else if (gating && error.isEmpty()) {
                                val state by EngineChannel.status.collectAsState()
                                NexioText(state.message,style=NexioTheme.textStyles.body1,color=NexioTheme.colorScheme.onBackground)
                                if (state.mustWait) {
                                    val offer=state.offer
                                    Button({ approval=offer; gating=false; attempt++ }, Modifier.fillMaxWidth(),
                                        colors=ButtonDefaults.buttonColorsPrimary()) {
                                        NexioText(if (offer==null) "重试" else "使用当前网络下载 · ${offer.sizeLabel}")
                                    }
                                    if (offer!=null) Button({ approval=null; gating=false; attempt++ },Modifier.fillMaxWidth()) {
                                        NexioText("已连接 Wi-Fi，重新检查")
                                    }
                                    Button({finish()},Modifier.fillMaxWidth()){ NexioText("退出") }
                                } else LinearProgressIndicator(Modifier.fillMaxWidth(),state.progress)
                            } else if (error.isEmpty()) {
                                task?.let { job ->
                                    DownloadStatus(job,"正在检查下载文件…",opening=true,onStop={ job.stop(); finish() })
                                }
                            } else {
                                NexioText(error,style=NexioTheme.textStyles.body1, color=NexioTheme.colorScheme.onBackground)
                                Button({ error=""; attempt++ }, Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText(if (forceFull) "分项下载启动组件" else "继续下载") }
                                if (smaller && !forceFull) FlatTextButton("改为分项下载（约 $totalMB MB）",{
                                    forceFull=true; error=""; attempt++
                                },Modifier.fillMaxWidth(),textColor=NexioTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        })
    }
}
