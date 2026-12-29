package cn.songxu.download

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed
import java.io.File

private const val CHANNEL = "verity_files"
private const val FINISHED = 2483

/** Register before STARTED. Notification permission is optional, not a download gate. */
class DownloadAccess(private val host: ComponentActivity) {
    private val permission = host.registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val manager get() = host.getSystemService(NotificationManager::class.java)
    private val background = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { host.moveTaskToBack(true) }
    }
    private val service = if (Application.getProcessName().endsWith(":starter"))
        BootstrapDownloads::class.java else PlayDownloads::class.java
    val visible get() = host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    init { host.onBackPressedDispatcher.addCallback(host, background) }

    fun begin() {
        if (background.isEnabled) return
        manager.cancel(FINISHED)
        val permissionName = Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT >= 33 && host.checkSelfPermission(permissionName) != PackageManager.PERMISSION_GRANTED) {
            runCatching {
                // Both processes see this marker, including when an existing user updates.
                if (File(host.noBackupFilesDir, "asked_download_notifications").createNewFile())
                    permission.launch(permissionName)
            }
        }
        background.isEnabled = true
        PlayDownloads.requested = true
        try {
            host.startForegroundService(Intent(host, service).putExtra("returnTo", host.javaClass.name))
        } catch (failure: RuntimeException) {
            PlayDownloads.requested = false
            android.util.Log.w("Verity", "Continuing in the app", failure)
        }
    }

    fun end(message: String? = null) {
        if (!background.isEnabled) return
        background.isEnabled = false
        PlayDownloads.requested = false
        if (message != null && !visible && !host.isFinishing && manager.areNotificationsEnabled()) {
            runCatching {
                val notification = buildNotice(host,host.javaClass.name,message,"点这里回到 Verity",null)
                    .setAutoCancel(true).build()
                manager.notify(FINISHED, notification)
            }
        }
    }

    suspend fun resumeWhenVisible() {
        host.lifecycle.withResumed { manager.cancel(FINISHED) }
    }
}

private fun buildNotice(ctx: Context, screen: String, title: String, detail: String, job: Transfer?): Notification.Builder {
    val open = Intent().setClassName(ctx, screen)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val pending = PendingIntent.getActivity(ctx, 8, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    return Notification.Builder(ctx, CHANNEL)
        .setSmallIcon(if (job == null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_download)
        .setContentTitle(title).setContentText(detail).setOnlyAlertOnce(true)
        .setContentIntent(pending).setOngoing(job != null)
        .setCategory(Notification.CATEGORY_PROGRESS).apply {
            if (job != null) {
                val file = job.currentFile()
                val total = file?.total ?: job.total
                val done = file?.done ?: job.done
                val percent = if (total > 0) (done.coerceIn(0,total)*100/total).toInt() else 0
                setProgress(100,percent,total <= 0 || (done>=total && !job.checking))
                if (Build.VERSION.SDK_INT >= 31)
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
        }
}

/** Runs in the same process as its Transfer. No second downloader or duplicate file writers. */
open class PlayDownloads : Service() {
    companion object {
        @Volatile internal var requested = false
        @Volatile var running = false
            private set
    }
    private val id get() = if (this is BootstrapDownloads) 2481 else 2482
    private val loop = Handler(Looper.getMainLooper())
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val network by lazy { getSystemService(ConnectivityManager::class.java) }
    private lateinit var screen: String
    private var lock: PowerManager.WakeLock? = null
    private var last = ""
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        screen = intent?.getStringExtra("returnTo") ?: return START_NOT_STICKY.also { stopSelf(startId) }
        loop.removeCallbacksAndMessages(null)
        try {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL,"游戏文件下载",NotificationManager.IMPORTANCE_LOW))
            startForeground(id, notice(Transfer.current()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            running = true
            loop.post(tick)
        } catch (failure: RuntimeException) {
            android.util.Log.w("Verity","Background download unavailable",failure)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun notice(job: Transfer): Notification {
        val file=job.currentFile()
        val title = when {
            job.stopped -> "正在保存进度"
            job.paused -> "下载已暂停"
            job.checking -> job.title
            job.offline -> "等待网络恢复"
            file!=null -> file.name.substringBefore(" · ")
            job.total > 0 && job.done >= job.total -> "正在整理文件"
            job.retryAt > Transfer.now() -> "网络不稳定，正在重试"
            else -> job.title.ifBlank { "准备下载" }
        }
        val total = file?.total ?: job.total
        val detail = when {
            job.paused -> "点这里返回，选择继续下载"
            job.offline && !job.checking -> "联网后自动继续"
            file!=null && file.parts.isNotEmpty() -> {
                val names=file.parts.filter { it.started && !it.ready }.joinToString("、") { it.name }
                "${file.done*100/file.total}%  ·  " + names.ifBlank { "正在检查文件" }
            }
            job.components.isNotEmpty() && total>0 -> {
                val names=job.components.filter { it.started && !it.ready }.joinToString("、") { it.name }
                "${job.done.coerceIn(0L,total)*100/total}%  ·  " + names.ifBlank { "正在整理组件" }
            }
            total <= 0 || (file==null && !job.checking && job.done >= total) -> job.detail.ifBlank { "点这里查看进度" }
            else -> {
                val done = (file?.done ?: job.done).coerceIn(0,total)
                "${done*100/total}%  ·  ${done/1000000} / ${(total+999999)/1000000} MB"
            }
        }
        last = title + detail
        return buildNotice(this,screen,title,detail,job).build()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!requested) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val job = Transfer.current()
            val caps = network.getNetworkCapabilities(network.activeNetwork)
            job.networkAvailable(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
            if (!job.active || job.paused || job.offline || job.stopped) releaseCpu()
            else if (lock?.isHeld != true) {
                lock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Verity:download").apply { acquire(10 * 60_000L) }
            }
            val previous = last
            val updated = notice(job)
            if (!notifications.areNotificationsEnabled()) last = ""
            else if (last != previous) runCatching { notifications.notify(id,updated) }
            loop.postDelayed(this,1000)
        }
    }
    private fun releaseCpu() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        Transfer.current().stop()
        requested = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        running = false
        loop.removeCallbacksAndMessages(null)
        releaseCpu()
        super.onDestroy()
    }
}
class BootstrapDownloads : PlayDownloads()
