package cn.songxu.download

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.button.FlatTextButton
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import kotlinx.coroutines.delay
import java.util.Locale

private fun volume(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.ROOT,"%.1f MB",n/1e6)
    n >= 1_000 -> "${n/1000} KB"
    else -> "$n B"
}

private fun remaining(seconds: Long): String = when {
    seconds < 60 -> "${seconds.coerceAtLeast(1)} 秒"
    seconds < 3600 -> "${seconds/60} 分 ${seconds%60} 秒"
    else -> "${seconds/3600} 小时 ${seconds%3600/60} 分"
}

/** Layout shared by the bootstrap, runtime, mod and optional local chat screens. */
@Composable
fun DownloadStatus(job: Transfer, message: String, onStop: (() -> Unit)?=null, opening: Boolean=false) {
    val network=LocalContext.current.getSystemService(ConnectivityManager::class.java)
    var tick by remember(job) { mutableLongStateOf(Transfer.now()) }
    var speed by remember(job) { mutableLongStateOf(0) }
    LaunchedEffect(job) {
        var before=job.network.get()
        var then=Transfer.now()
        while (job.active) {
            val caps=network?.getNetworkCapabilities(network.activeNetwork)
            job.networkAvailable(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true)
            tick=Transfer.now()
            val elapsed=tick-then
            if (elapsed >= 1000) {
                val received=job.network.get()
                val now=(received-before)*1000/elapsed
                speed=when {
                    job.paused || job.offline || tick-job.lastRead>3500 -> 0
                    speed==0L -> now
                    else -> (speed*2+now)/3
                }
                before=received
                then=tick
            }
            delay(300)
        }
    }
    // Avoid racing through several transient 0–100% bars on an already prepared phone.
    val started = remember(job) { Transfer.now() }
    val now=tick
    val local=job.checking
    if (opening && !job.stopped && !job.paused && !job.offline &&
        (local || job.total==0L) && now-started<500L && job.network.get()==0L) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            NexioText("正在打开 Verity…",style=NexioTheme.textStyles.body1,color=NexioTheme.colorScheme.onBackground)
            LinearProgressIndicator(Modifier.fillMaxWidth(),null)
        }
        return
    }
    val file=job.currentFile()
    val parts=file?.parts?.takeIf { it.isNotEmpty() } ?: job.components
    val running=parts.filter { it.started && !it.ready }
    val total=file?.total ?: job.total
    val done=(file?.done ?: job.done).coerceIn(0,total.coerceAtLeast(0))
    val ratio=if (total>0) done.toFloat()/total else null
    val retry=(job.retryAt-now+999)/1000
    val checking=!local && !job.paused && !job.offline && done>0 && done==total
    val retrying=!local && retry>0 && (job.lastRead==0L || tick-job.lastRead>1000)
    val title=when {
        job.stopped -> "正在保存进度…"
        job.paused -> "下载已暂停"
        job.offline && !local -> "等待网络连接"
        retrying -> "网络不稳定，${retry} 秒后重试"
        file!=null -> file.name.substringBefore(" · ")
        checking && parts.isNotEmpty() -> "正在校验组件"
        checking -> message.ifBlank { "正在检查文件…" }
        else -> job.title
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            NexioText(title,Modifier.weight(1f),style=NexioTheme.textStyles.title3, color=NexioTheme.colorScheme.onBackground)
            if (ratio!=null && !checking) NexioText("${if(done==total) 100 else (ratio*100).toInt().coerceAtMost(99)}%",style=NexioTheme.textStyles.title3, color=NexioTheme.colorScheme.onBackground)
        }
        LinearProgressIndicator(Modifier.fillMaxWidth(),if (checking) null else ratio)
        if (total>0 && !checking) NexioText("${volume(done)} / ${volume(total)}",style=NexioTheme.textStyles.body1, color=NexioTheme.colorScheme.onBackground)
        if (file!=null) NexioText(file.name.substringAfter(" · "),style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onSurfaceVariantSummary)
        if (job.detail.isNotBlank() && !checking && file==null) NexioText(job.detail,style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onBackground)
        if (parts.isNotEmpty()) {
            val ready=parts.count { it.ready }
            val names=running.joinToString("、") { it.name }
            NexioText("已就绪 $ready / ${parts.size} 项" + if(names.isEmpty()) "" else "  ·  $names",
                style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
        }
        if (job.fileCount>0 && file==null) NexioText("已完成 ${job.files} / ${job.fileCount} 个文件",style=NexioTheme.textStyles.body2, color=NexioTheme.colorScheme.onBackground)
        val steps=job.processors
        val current=job.processed
        if (steps>current) {
            NexioText("安装模组加载器　${current+1} / $steps",style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onBackground)
            LinearProgressIndicator(Modifier.fillMaxWidth(), current.toFloat()/steps)
        }
        val hint=when {
            job.stopped -> "下次可以接着下载。"
            job.paused -> "已下载的部分会保留。"
            job.offline && !local -> "连上网络后会自动继续。"
            retrying -> "不用从头下载。"
            local -> "完成后会自动继续。"
            checking -> "已下载 "+volume(done)+"，正在整理文件。"
            steps>current && file==null && total==0L -> "安装完成后会自动继续。"
            job.lastRead==0L -> "正在连接，下载进度会自动保存。"
            total==0L && speed>0 -> "本次已下载 "+volume(job.network.get())+"  ·  "+volume(speed)+"/s"
            speed>0 -> volume(speed)+"/s"+if ((file==null || parts.isNotEmpty()) && total>done) "  ·  预计还要 "+remaining((total-done)/speed) else ""
            total==0L && job.network.get()>0 -> "本次已下载 "+volume(job.network.get())
            else -> "正在连接，下载进度会自动保存。"
        }
        NexioText(hint,style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onSurfaceVariantSummary)
        if (!job.stopped && !local && !checking) {
            if (!job.paused && !job.offline && PlayDownloads.running)
                NexioText("可以切到其他应用，下载会继续。",style=NexioTheme.textStyles.body2,
                    color=NexioTheme.colorScheme.onBackground)
            Button({ job.toggle() },Modifier.fillMaxWidth(), colors=if (job.paused) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
                NexioText(if(job.paused) "继续下载" else "暂停下载")
            }
            if (!job.paused && retrying && !job.offline)
                FlatTextButton("立即重试",{ job.retryNow() },Modifier.fillMaxWidth(),textColor=NexioTheme.colorScheme.primary)
            if (onStop!=null && (job.paused || job.offline))
                FlatTextButton("稍后再下",onStop,Modifier.fillMaxWidth(),textColor=NexioTheme.colorScheme.primary)
        }
        if (parts.isNotEmpty()) {
            // Keep controls reachable even when the complete list extends below the fold.
            for (part in running + (parts - running)) {
                val bytes=part.bytes.coerceIn(0L,part.size)
                val ready=part.ready
                val label=when {
                    ready -> "已就绪"
                    !part.started -> "等待中"
                    bytes==part.size -> "校验中"
                    job.paused -> "已暂停"
                    job.offline -> "等待网络"
                    else -> "${bytes*100/part.size}%"
                }
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        NexioText(part.name,Modifier.weight(1f),style=NexioTheme.textStyles.body1,
                            color=NexioTheme.colorScheme.onBackground)
                        NexioText("${volume(part.size)}  ·  $label",style=NexioTheme.textStyles.body2,
                            color=if (ready) NexioTheme.colorScheme.primary else NexioTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (part.started && !ready)
                        LinearProgressIndicator(Modifier.fillMaxWidth(), if (bytes==part.size) null else bytes.toFloat()/part.size)
                }
            }
        }
    }
}
