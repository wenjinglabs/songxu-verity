package com.tungsten.fcl.activity

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.ResultReceiver
import cn.songxu.download.EngineChannel
import cn.songxu.download.Transfer
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.button.FlatTextButton
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import com.tungsten.fcl.BuildConfig
import kotlinx.coroutines.*

internal class UpdatePrompt(private val host: MainActivity) {
    private enum class Stage { IDLE, CHECKING, CURRENT, OFFER, GETTING, READY, PERMISSION, VERIFYING, ERROR }
    private var stage by mutableStateOf(Stage.IDLE)
    private var release by mutableStateOf<VerityRelease?>(null)
    private var transferLabel by mutableStateOf("下载更新")
    private var percent by mutableIntStateOf(0)
    private var error by mutableStateOf("")
    private var work: Job? = null
    private var lastCheck: Long? = null
    private var waitingForPermission = false
    private val prefs by lazy { host.getSharedPreferences("verity_updates", 0) }
    private var awaitingInstall = false
    private var returnedWithoutInstalling by mutableStateOf(false)

    @Suppress("DEPRECATION")
    private fun installed() = host.packageManager.getPackageInfo(host.packageName, 0)

    @Composable
    fun UpgradeNote() {
        val pkg = remember { installed() }
        val code = pkg.longVersionCode
        val updated = code == BuildConfig.VERSION_CODE.toLong() &&
            pkg.versionName == BuildConfig.VERSION_NAME &&
            (pkg.lastUpdateTime > pkg.firstInstallTime || prefs.getLong("requested", -1L) == code)
        val show = remember { updated && prefs.getLong("seen", -1L) != code }
        if (EngineChannel.supported(host)) {
            val applied by EngineChannel.applied.collectAsState()
            if (applied != null) NexioText("组件 $applied 已生效",
                style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.primary)
            ComponentStatus(home = true)
        }
        if (show) {
            NexioText("应用已更新到 " + pkg.versionName,
                style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.primary)
            DisposableEffect(code) {
                prefs.edit().putLong("seen", code).remove("requested").apply()
                onDispose { }
            }
        }
    }
    var visible by mutableStateOf(false)
        private set

    private val permission = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (waitingForPermission) {
            waitingForPermission = false
            if (host.packageManager.canRequestPackageInstalls()) install()
            else stage = Stage.PERMISSION
        }
    }

    fun resume() {
        EngineChannel.refresh(host, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, force=false)
        if (awaitingInstall) {
            awaitingInstall = false
            val target = release
            if (target != null && installed().longVersionCode < target.code) {
                returnedWithoutInstalling = true
                stage = Stage.READY
                visible = true
                return
            }
        }
        if (visible || work?.isActive == true || host.preparing || host.verityLaunch.isNotEmpty()) return
        val elapsed = SystemClock.elapsedRealtime()
        if (lastCheck?.let { elapsed - it < 30 * 60_000L } == true) return
        checkLatest(false)
    }

    private var postponed = false
    private val required get() = release?.required == true

    fun blocksGame(): Boolean {
        if (!required) return false
        visible = true
        return true
    }

    // Join an in-flight home check. A slow update server must never prevent offline play.
    suspend fun beforePlay(): Boolean {
        if (blocksGame()) return false
        if (postponed && lastCheck?.let { SystemClock.elapsedRealtime() - it < 30 * 60_000L } == true) return true
        if ((postponed || release == null) && stage != Stage.CHECKING) checkLatest(false)
        // Timeout only the wait. The Activity owns the check, even during game preparation.
        if (stage == Stage.CHECKING) withTimeoutOrNull(4000L) { work?.join() }
        if (blocksGame()) return false
        if (stage == Stage.CHECKING) return !visible
        if (postponed) return true
        if (release != null && stage != Stage.ERROR) {
            visible = true
            return false
        }
        return !visible
    }

    fun dismiss() {
        if (required) return
        if (release != null && visible) {
            postponed = true
            lastCheck = SystemClock.elapsedRealtime()
        }
        visible = false
        work?.cancel()
        if (stage == Stage.GETTING || stage == Stage.VERIFYING) stage = Stage.OFFER
        if (stage == Stage.CHECKING) stage = Stage.IDLE
    }

    private fun checkLatest(manual: Boolean) {
        if (work?.isActive == true) {
            if (manual && !EngineChannel.supported(host)) visible = true
            return
        }
        postponed = false
        lastCheck = null
        returnedWithoutInstalling = false
        release = VerityUpdate.cachedRequirement(host)
        visible = required || (manual && !EngineChannel.supported(host))
        stage = Stage.CHECKING
        work = host.lifecycleScope.launch {
            try {
                val next = runInterruptible(Dispatchers.IO) {
                    val result = try {
                        VerityUpdate.latest(host)
                    } catch (e: java.io.IOException) {
                        if (manual || Thread.currentThread().isInterrupted) throw e
                        Thread.sleep(700)
                        VerityUpdate.latest(host)
                    }
                    runCatching { VerityUpdate.clean(host, result) }
                    result
                }
                lastCheck = SystemClock.elapsedRealtime()
                release = next
                if (next == null) {
                    stage = Stage.CURRENT
                    // The settings page shows both results together. An APK-only
                    // "up to date" dialog would cover a pending component.
                    if (EngineChannel.supported(host)) visible = false
                } else {
                    stage = Stage.OFFER
                    visible = true
                    if (VerityUpdate.wifi(host) || VerityUpdate.apk(host, next).exists()) {
                        download(next, auto = true)
                    } else visible = true
                }
            } catch (e: CancellationException) { throw e }
            catch (failure: Exception) {
                cn.songxu.download.Support.event("update_error","apk_check",failure)
                lastCheck = null
                error = if (required) "暂时无法刷新，仍需更新至 ${release?.version}。可重试下载或重新检查。"
                    else "暂时检查不了安装包更新，请稍后重试。"
                // The component check is independent. Keep its result and actions accessible.
                if (required || (manual && !EngineChannel.supported(host))) visible=true
                stage = Stage.ERROR
            }
        }
    }

    private fun download(next: VerityRelease, auto: Boolean) {
        stage = Stage.GETTING
        transferLabel = "检查本机版本"
        percent = 0
        val wifiOnly = auto
        work = host.lifecycleScope.launch {
            try {
                runInterruptible(Dispatchers.IO) {
                    VerityUpdate.prepare(host, next, wifiOnly) { label, value -> transferLabel = label; percent = value }
                }
                stage = Stage.READY
            } catch (e: CancellationException) {
                ensureActive()
                stage = Stage.OFFER
            } catch (e: Exception) {
                cn.songxu.download.Support.event("update_error","apk_download",e)
                error = when {
                    e is VerityUpdate.InvalidApk -> "安装包校验没通过，请重新下载。"
                    host.cacheDir.usableSpace < next.item.bytes() -> "手机空间不足，腾出一些空间后再试。"
                    else -> "下载中断了，重试可以接着下载。"
                }
                stage = Stage.ERROR
            }
            visible = true
        }
    }

    private fun install() {
        val next = release ?: return
        if (!host.packageManager.canRequestPackageInstalls()) {
            stage = Stage.PERMISSION
            return
        }
        stage = Stage.VERIFYING
        work = host.lifecycleScope.launch {
            try {
                runInterruptible(Dispatchers.IO) { VerityUpdate.verify(host, next) }
                stage = Stage.READY
                if (!host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                val uri = FileProvider.getUriForFile(host, host.packageName + ".provider", VerityUpdate.apk(host, next))
                prefs.edit().putLong("requested",next.code.toLong()).apply()
                host.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                awaitingInstall = true
                visible = false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = if (e is VerityUpdate.InvalidApk) "安装包校验没通过，请重新下载。" else "安装页没能打开，请再试一次。"
                stage = Stage.ERROR
            }
        }
    }

    private fun requestPermission() {
        try {
            waitingForPermission = true
            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + host.packageName)))
        } catch (_: Exception) {
            waitingForPermission = false
            error = "请在手机设置里允许嵩序黄豆安装应用，再回来重试。"
            stage = Stage.ERROR
        }
    }

    private var restarting by mutableStateOf(false)
    private var restartNote by mutableStateOf("")

    private fun safeToRestart() = !host.preparing && host.verityLaunch.isEmpty() &&
        !Transfer.current().active && !JVMActivity.gameWindowOpen() && !RoomSession.hasPlan() &&
        !awaitingInstall && !waitingForPermission && release == null &&
        stage !in listOf(Stage.GETTING,Stage.VERIFYING,Stage.CHECKING) &&
        EngineChannel.status.value.ready != null && !host.isFinishing && !host.isDestroyed

    private fun applyComponent() {
        if (restarting || !host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (!safeToRestart()) {
            restartNote = "请先结束游戏、联机或下载，等待更新检查完成。"
            return
        }
        restarting = true
        restartNote = ""
        val main = Handler(Looper.getMainLooper())
        val receiver = object : ResultReceiver(main) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode != 1 || !restarting || !safeToRestart()) return
                // The private activity is already in the foreground in :starter
                // and watches this exact process via a Binder death recipient.
                host.finishAffinity()
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        try {
            // The starter cannot load the engine's (R8-renamed) anonymous subclass.
            // Send only the framework ResultReceiver proxy backed by the same Binder.
            val parcel = Parcel.obtain()
            val remote = try {
                receiver.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                ResultReceiver.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
            val args = Bundle().apply {
                putBinder("owner", Binder())
                putParcelable("ready", remote)
            }
            host.startActivity(Intent().setClassName(host,"cn.songxu.start.ApplyUpdateActivity").putExtras(args))
        } catch (e: RuntimeException) {
            cn.songxu.download.Support.event("update_error","apply",e)
            restarting = false
            restartNote = "无法自动重启，请完全退出应用后再打开。"
            return
        }
        main.postDelayed({
            if (restarting) {
                restarting=false
                restartNote="未完成重启，请完全退出应用后再打开。"
            }
        }, 5500)
    }

    @Composable
    private fun ComponentStatus(home: Boolean) {
        val state by EngineChannel.status.collectAsState()
        if (home && state.ready == null) return
        val colors = NexioTheme.colorScheme
        NexioText(state.message,style=NexioTheme.textStyles.body2,color=colors.onSurfaceVariantSummary)
        if (state.progress != null) LinearProgressIndicator(Modifier.fillMaxWidth(), state.progress)
        if (!home && release == null) state.offer?.let { offer ->
            Button({
                EngineChannel.refresh(host,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,approved=offer)
            }, Modifier.fillMaxWidth(), enabled = !restarting && !host.preparing,
                colors=ButtonDefaults.buttonColorsPrimary()) {
                NexioText("使用当前网络下载 · 约 ${offer.sizeLabel}")
            }
        }
        if (state.ready != null && release == null) {
            if (restartNote.isNotEmpty()) NexioText(restartNote,style=NexioTheme.textStyles.body2,color=colors.error)
            Button(::applyComponent,Modifier.fillMaxWidth(),
                enabled = !restarting && stage != Stage.CHECKING && !host.preparing,
                colors=ButtonDefaults.buttonColorsPrimary()) {
                NexioText(if (restarting) "正在重启…" else "重启并应用 ${state.ready}")
            }
        }
    }

    @Composable
    fun ManualCheck() {
        val current = remember { installed().versionName }
        val supported = EngineChannel.supported(host)
        if (supported) {
            NexioText("当前组件 ${BuildConfig.VERSION_NAME}", style=NexioTheme.textStyles.title3,
                color=NexioTheme.colorScheme.onBackground)
            ComponentStatus(home=false)
            val apkStatus = when (stage) {
                Stage.CURRENT -> "安装包 $current · 无需重新安装"
                Stage.CHECKING -> "安装包 $current · 检查中…"
                Stage.ERROR -> "安装包 $current · $error"
                else -> release?.let { "安装包 $current · 可更新至 ${it.version}" } ?: "安装包 $current"
            }
            NexioText(apkStatus,style=NexioTheme.textStyles.body2,
                color=NexioTheme.colorScheme.onSurfaceVariantSummary)
        } else {
            NexioText("应用版本 $current",style=NexioTheme.textStyles.body2,
                color=NexioTheme.colorScheme.onSurfaceVariantSummary)
        }
        FlatTextButton("检查更新", {
            if (!host.preparing && !restarting) {
                EngineChannel.refresh(host,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE)
                checkLatest(true)
            }
        },
            Modifier.fillMaxWidth(), textColor = NexioTheme.colorScheme.primary)
    }

    @Composable
    fun Dialog() {
        if (!visible) return
        if (!required && EngineChannel.supported(host) && (stage == Stage.CHECKING || stage == Stage.CURRENT)) return
        val next = release
        val title = when {
            next == null -> "检查更新"
            next.required -> "需要更新至 " + next.version
            else -> "嵩序黄豆 " + next.version
        }
        val message = when (stage) {
            Stage.CHECKING -> "正在检查新版本…"
            Stage.CURRENT -> "应用 " + installed().versionName + " 已是最新版。"
            Stage.OFFER -> "发现新版本，约 ${next?.sizeMB} MB。现在下载可能会用手机流量。"
            Stage.GETTING -> "正在$transferLabel $percent%"
            Stage.READY -> if (returnedWithoutInstalling) "安装还没完成，当前仍是 " + installed().versionName + "。可以继续安装。"
                else "下载完成，请在系统安装页确认更新。角色和存档会保留。"
            Stage.PERMISSION -> "请在下一页允许嵩序黄豆安装应用，打开后返回这里继续。"
            Stage.VERIFYING -> "正在检查安装包…"
            Stage.ERROR -> error
            Stage.IDLE -> return
        }
        val action = when (stage) {
            Stage.OFFER -> "下载更新"
            Stage.READY -> if (returnedWithoutInstalling) "继续安装" else "安装更新"
            Stage.PERMISSION -> "去允许"
            Stage.ERROR -> "重试"
            else -> null
        }
        OverlayDialog(show = true, title = title, onDismissRequest = ::dismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (required) NexioText("当前版本需更新后才能进入游戏。请在系统安装页确认，原有存档会保留。",
                    style = NexioTheme.textStyles.body2, color = NexioTheme.colorScheme.onSurface)
                NexioText(message, style = NexioTheme.textStyles.body2, color = NexioTheme.colorScheme.onSurface)
                if (stage == Stage.GETTING || stage == Stage.CHECKING || stage == Stage.VERIFYING)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), if (stage == Stage.GETTING) percent / 100f else null)
                if (action != null) Button({
                    when (stage) {
                        Stage.OFFER -> next?.let { download(it, auto = false) }
                        Stage.READY -> install()
                        Stage.PERMISSION -> requestPermission()
                        Stage.ERROR -> if (next != null) download(next, auto = false) else checkLatest(true)
                        else -> Unit
                    }
                }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { NexioText(action) }
                if (required) {
                    if (action != null) FlatTextButton("重新检查", { checkLatest(true) },
                        Modifier.fillMaxWidth(), textColor = NexioTheme.colorScheme.primary)
                    Button({ host.finish() }, Modifier.fillMaxWidth()) { NexioText("退出启动器") }
                } else Button(::dismiss, Modifier.fillMaxWidth()) {
                    NexioText(when (stage) {
                        Stage.CURRENT -> "知道了"
                        Stage.CHECKING, Stage.GETTING, Stage.VERIFYING -> "取消"
                        else -> "下次再说"
                    })
                }
            }
        }
    }
}
