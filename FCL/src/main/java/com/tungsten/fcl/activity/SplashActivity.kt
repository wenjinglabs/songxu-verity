package com.tungsten.fcl.activity

import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.theme.NexioTheme
import com.haooz.nexioui.button.*
import com.haooz.nexioui.text.NexioText
import cn.songxu.download.Transfer
import cn.songxu.download.DownloadStatus
import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.mio.JavaManager
import com.mio.manager.RendererManager
import com.mio.util.getSystemDnsServerAddresses
import com.tungsten.fcl.R
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.util.LegalAgreement
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.FileUtils
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.util.LocaleUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Paths
import java.util.Locale
import java.util.logging.Level

@SuppressLint("CustomSplashScreen")
class SplashActivity : FCLActivity() {
    private val downloads = cn.songxu.download.DownloadAccess(this)
    var lwjgl: Boolean = false
    var cacio: Boolean = false
    var cacio17: Boolean = false
    var java8: Boolean = false
    var java17: Boolean = false
    var java21: Boolean = false
    var java25: Boolean = false
    var jna: Boolean = false
    private lateinit var sharedPreferences: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installSplashScreen()
        sharedPreferences = getSharedPreferences("launcher", MODE_PRIVATE)
        setContentView(ComposeView(this).apply {
            setContent {
                NexioTheme(isDark = isSystemInDarkTheme()) {
                    cn.songxu.download.LauncherBarColors(this@SplashActivity)
                    var accepted by remember { mutableStateOf(LegalAgreement.isAccepted(this@SplashActivity)) }
                    var attempt by remember { mutableIntStateOf(0) }
                    var error by remember { mutableStateOf("") }
                    var transfer by remember { mutableStateOf<Transfer?>(null) }
                    DisposableEffect(Unit) { onDispose { transfer?.stop() } }
                    var status by remember { mutableStateOf("正在准备游戏…") }
                    Column(Modifier.fillMaxSize().background(NexioTheme.colorScheme.background)
                        .safeDrawingPadding().then(if (accepted) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(20.dp), verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        if (accepted) cn.songxu.download.JourneyArt(error.isEmpty())
                        else NexioText("Verity", style=NexioTheme.textStyles.title1, color=NexioTheme.colorScheme.onBackground)
                        if (!accepted) {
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
                                        it.readText().replace("{version}", com.tungsten.fcl.BuildConfig.VERSION_NAME)
                                    }
                                }.getOrNull() }
                                NexioText(text ?: "协议读取失败", Modifier.weight(1f).verticalScroll(rememberScrollState()), style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Button({ finish() }, Modifier.weight(1f)) { NexioText("退出") }
                                    if (text != null) Button({ LegalAgreement.accept(this@SplashActivity); accepted=true },
                                        Modifier.weight(2f),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("同意并继续") }
                                }
                            }
                        } else {
                            LaunchedEffect(attempt) {
                                keepScreenOn = true
                                val session=Transfer.begin("下载游戏运行包")
                                session.phase("读取游戏设置", "正在查找本机文件", 0, true)
                                transfer=session
                                try {
                                    withContext(Dispatchers.IO) {
                                        FCLPath.loadPaths(this@SplashActivity)
                                        Logging.start(Paths.get(FCLPath.LOG_DIR))
                                        initState()
                                        VerityRuntime.install(this@SplashActivity, {
                                            runOnUiThread { if (session.active && !isDestroyed) downloads.begin() }
                                        }) {
                                            status=if (it.contains("%")) "正在检查游戏文件…" else it
                                        }
                                    }
                                    downloads.end("游戏环境已准备好")
                                    downloads.resumeWhenVisible()
                                    enterLauncher()
                                } catch (e: Transfer.Stopped) {
                                    finish()
                                } catch (e: Exception) { downloads.end("下载中断，点这里继续"); android.util.Log.e("Verity","Startup failed",e); error = playerMessage(e) }
                                finally { downloads.end(); session.finish(); keepScreenOn = false }
                            }
                            if (error.isEmpty()) {
                                transfer?.let { session ->
                                    DownloadStatus(session,status,onStop={ session.stop(); finish() })
                                }
                            } else {
                                NexioText(error.take(160), color=NexioTheme.colorScheme.error)
                                Button({ error=""; attempt++ }, Modifier.fillMaxWidth()) { NexioText("再试一次") }
                            }
                        }
                    }
                }
            }
        })
    }

    fun onLegalAgreementAccepted() { recreate() }

    fun enterLauncher() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                RendererManager.init(this@SplashActivity)
                JavaManager.init()
                Controllers.init()
                runCatching { ConfigHolder.init() }.exceptionOrNull()?.let {
                    Logging.LOG.log(Level.WARNING, it.message)
                }
                if (System.currentTimeMillis() - sharedPreferences.getLong(
                        "clear_cache", 0L
                    ) >= 3 * 1000 * 60 * 60 * 24
                ) {
                    FileUtils.cleanDirectoryQuietly(File(FCLPath.CACHE_DIR).getParentFile())
                    sharedPreferences.edit {
                        putLong("clear_cache", System.currentTimeMillis())
                    }
                }
            }
            downloads.resumeWhenVisible()
            startActivity(
                Intent(this@SplashActivity, MainActivity::class.java),
                ActivityOptionsCompat.makeCustomAnimation(this@SplashActivity, 0, 0).toBundle()
            )
            finish()
        }
    }

    private fun initState() {
        try {
            val resolvFile = File(FCLPath.JAVA_PATH, "resolv.conf")
            val servers = buildSet {
                getSystemDnsServerAddresses()
                    // JNDI DNS 的 nameserver 解析无法处理裸 IPv6 地址，仅保留 IPv4
                    ?.filterNot { it.contains(':') }
                    ?.let { addAll(it) }

                // 按地区获取公共 DNS
                if (LocaleUtils.getSystemLocale().displayName != Locale.CHINA.displayName) {
                    add("1.1.1.1")
                    add("1.0.0.1")
                } else {
                    add("223.5.5.5")
                    add("119.29.29.29")
                }
            }
            Logging.LOG.log(Level.INFO, "Using DNS servers for game: $servers")
            val configText = servers.joinToString(separator = "\n") { "nameserver $it" }
            runCatching {
                // 配置文件不存在或内容不一致时覆写一次
                if (!resolvFile.exists() || resolvFile.readText().trim() != configText.trim()) {
                    resolvFile.writeText(configText)
                }
            }.onFailure {
                Logging.LOG.log(Level.WARNING, "Failed to create resolv.conf", it)
                resolvFile.delete()
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }
}
