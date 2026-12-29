package com.tungsten.fcl.activity

import android.Manifest
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import cn.songxu.download.Transfer
import kotlinx.coroutines.delay

/** A private local turn. Only the explicit Send button submits the editable transcript. */
internal class PhoneVoice private constructor(private val host:JVMActivity, private val server:DialogServer) {
    companion object {
        @JvmStatic fun attach(host:JVMActivity):PhoneVoice? = ChatSession.server?.let { PhoneVoice(host,it) }
    }
    private val ui=Handler(Looper.getMainLooper())
    private val worker=HandlerThread("OfflineVoice",Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val io=Handler(worker.looper)
    private val files=VoiceFiles(host,server.game)
    private val prefs=host.getSharedPreferences("play_options",0)
    private val showButton=prefs.getBoolean("voice_button",true)
    private val read=prefs.getBoolean("read_aloud",true)
    private var foreground=false
    private var dead=false
    private var playing by mutableStateOf(false)
    private var open by mutableStateOf(false)
    private var listening by mutableStateOf(false)
    private var decoding by mutableStateOf(false)
    private var draft by mutableStateOf("")
    private var answer by mutableStateOf<LocalDialogue.Line?>(null)
    private var hint by mutableStateOf("")
    private var job by mutableStateOf<Transfer?>(null)
    private var ready by mutableStateOf(false)
    @Volatile private var turn=0
    @Volatile private var finish=false
    private var engine=0L // worker only
    private val unload=Runnable {
        if(engine!=0L) {
            VoiceNative.dispose(engine)
            engine=0L
        }
    }
    private val permission=host.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(open && !dead) hint=if(granted) "已允许。点「说话」开始。" else "麦克风未开启，可以打字。"
    }

    init {
        if(showButton) {
            val view=ComposeView(host).apply {
                translationX=resources.displayMetrics.heightPixels * 0.24f
                setContent {
                    if(playing || open) NexioTheme(isDark=true) {
                        Button({
                            open=true
                            if(!ready && files.installed()) install()
                        },Modifier.widthIn(min=68.dp)) { NexioText("语音") }
                        if(open) panel()
                    }
                }
            }
            host.addContentView(view,FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        if(read) server.onReply=java.util.function.Consumer { line ->
            ui.post {
                if(foreground && !dead && !open && ChatSession.server===server) {
                    if(ready) speak(line)
                    else if(files.installed()) install(line)
                }
            }
        }
    }

    fun inWorld(value:Boolean) { if(showButton && playing!=value) playing=value }
    fun resume() { foreground=true }
    private fun cancelTurn() {
        turn++
        listening=false
        decoding=false
        hint=""
    }
    fun pause() {
        foreground=false
        cancelTurn()
        io.post(unload)
    }
    fun destroy() {
        dead=true
        server.onReply=null
        job?.stop()
        pause()
        worker.quitSafely()
        ui.removeCallbacksAndMessages(null)
    }

    private fun install(first:LocalDialogue.Line?=null) {
        if(job!=null || dead || ready || Transfer.current().active) return
        val active=Transfer.begin("检查语音包")
        job=active
        hint=""
        val id=turn
        io.post {
            val ok=try { files.prepare(active); true }
                catch(_:Exception) { false }
                catch(_:LinkageError) { false }
                finally { active.finish() }
            ui.post done@{
                if(dead) return@done
                job=null
                ready=ok
                hint=when {
                    active.stopped -> "下载已暂停，下次可继续。"
                    !ok -> "语音暂时没准备好。检查网络和剩余空间后重试，也可打字。"
                    else -> ""
                }
                if(ok && foreground && turn==id && read) (if(open) answer else first)?.let { speak(it) }
            }
        }
    }

    private fun send() {
        val text=draft.trim()
        if(text.isEmpty() || listening || ChatSession.server!==server) return
        val addressed=if(prefs.getBoolean("called",false) && !text.startsWith("Verity",true)) "Verity $text" else text
        val line=server.fromPhone(addressed)
        answer=line
        draft=""
        hint=""
        if(read && ready) speak(line)
    }

    private fun speak(line:LocalDialogue.Line) {
        if(!foreground || dead || listening || !ready || line.speech().isBlank()) return
        val id=++turn
        hint="黄豆正在准备回答…"
        io.post {
            if(id!=turn) return@post
            io.removeCallbacks(unload)
            val ok=runCatching {
                if(engine==0L) engine=VoiceNative.create(files.ryan.absolutePath)
                check(engine!=0L)
                val rate=IntArray(1)
                val audio=checkNotNull(VoiceNative.render(engine,line.speech(),rate))
                if(id==turn) play(id,audio,rate[0])
            }.isSuccess
            io.postDelayed(unload,30000)
            ui.post { if(turn==id) hint=if(ok) "" else "暂时无法播放原声，可以看文字。" }
        }
    }

    private fun play(id:Int,audio:FloatArray,rate:Int) {
        val fmt=AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()
        val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(fmt).setBufferSizeInBytes(maxOf(rate/2,
                AudioTrack.getMinBufferSize(rate,fmt.channelMask,fmt.encoding))).build()
        try {
            if(turn!=id) return
            track.play()
            ui.post { if(turn==id) hint="黄豆在说话…" }
            var offset=0
            while(offset<audio.size && turn==id) {
                val n=track.write(audio,offset,minOf(1024,audio.size-offset),AudioTrack.WRITE_BLOCKING)
                check(n>0)
                offset+=n
            }
            val end=SystemClock.elapsedRealtime()+1000
            while(turn==id && track.playbackHeadPosition<offset && SystemClock.elapsedRealtime()<end) Thread.sleep(15)
        } finally { track.release() }
    }

    private fun listen() {
        if(!open || !foreground || dead || !ready) return
        if(host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val id=++turn
        finish=false
        listening=true
        hint="正在准备麦克风…"
        io.post {
            if(id!=turn) return@post
            unload.run()
            val result=runCatching { record(id) }
            ui.post {
                if(turn==id && foreground && open) {
                    listening=false
                    decoding=false
                    val text=result.getOrNull().orEmpty().trim().take(160)
                    if(text.isNotEmpty()) draft=text
                    hint=when {
                        result.isFailure -> "听写暂不可用，检查麦克风权限或改用文字。"
                        text.isEmpty() -> "没听清，请再说一次。"
                        else -> "检查文字后点「发送」。"
                    }
                }
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun record(id:Int):String? {
        val channel=AudioFormat.CHANNEL_IN_MONO
        val format=AudioFormat.ENCODING_PCM_16BIT
        val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,channel,format,
            maxOf(8192,AudioRecord.getMinBufferSize(16000,channel,format)))
        val pcm=ShortArray(16000*12)
        var n=0
        try {
            if(turn!=id) return null
            mic.startRecording()
            check(mic.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            ui.post { if(turn==id) hint="我在听，请说普通话。说完停一会儿，或点「说完了」。" }
            var lastVoice=0
            val end=SystemClock.elapsedRealtime()+12000
            while(turn==id && !finish && n<pcm.size && SystemClock.elapsedRealtime()<end) {
                val len=mic.read(pcm,n,minOf(640,pcm.size-n))
                check(len>0)
                var energy=0L
                for(i in n until n+len) energy+=pcm[i]*pcm[i]
                n+=len
                if(energy>len*300L*300) lastVoice=n
                if(lastVoice>0 && n-lastVoice>19200 && n>28000) break
            }
        } finally {
            runCatching { mic.stop() }
            mic.release()
        }
        if(id!=turn || n<3200) return null
        ui.post { if(turn==id) { decoding=true; hint="正在听写…" } }
        return VoiceNative.recognize(files.root.absolutePath,pcm,n)
    }

    private fun close() {
        open=false
        cancelTurn()
    }

    @Composable private fun progress(active:Transfer) {
        var title by remember(active) { mutableStateOf(active.title) }
        var ratio by remember(active) { mutableStateOf<Float?>(null) }
        LaunchedEffect(active) {
            while(active.active) {
                val size=active.total
                ratio=if(size>0) (active.done.toFloat()/size).coerceIn(0f,1f) else null
                title=when {
                    active.stopped -> "正在暂停…"
                    active.retryAt>0 -> "网络慢，正在重试…"
                    else -> active.title
                }
                delay(200)
            }
        }
        NexioText(title+(ratio?.let { "  "+(it*100).toInt()+"%" } ?: ""))
        LinearProgressIndicator(Modifier.fillMaxWidth(),ratio)
        Button({active.stop()},Modifier.fillMaxWidth(),enabled=!active.stopped) { NexioText("暂停准备") }
    }

    @Composable private fun panel() {
        OverlayDialog(show=true,title="和 Verity 聊天",onDismissRequest={close()}) {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                answer?.let { NexioText(it.subtitle(),style=NexioTheme.textStyles.body2) }
                NexioText(hint.ifEmpty { if(ready) "说普通话，听黄豆用英语回答。只有你能看到这段对话。"
                    else "下载后可以离线说普通话，听黄豆用英语回答。录音不会保存或上传。" },style=NexioTheme.textStyles.footnote1)
                val active=job
                if(active!=null) progress(active)
                else if(!ready) Button({install()},Modifier.fillMaxWidth()) { NexioText("准备离线语音 · 32 MB") }
                TextField(value=draft,onValueChange={if(!listening) draft=it},label="想对我说什么？",singleLine=true,maxLength=160,modifier=Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(ready) Button({if(listening) finish=true else listen()},Modifier.weight(1f),enabled=!decoding) {
                        NexioText(if(decoding) "听写中" else if(listening) "说完了" else "说话")
                    }
                    Button({send()},Modifier.weight(1f),enabled=!listening && draft.isNotBlank(),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("发送") }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(ready && answer!=null) Button({answer?.let { speak(it) }},Modifier.weight(1f),enabled=!listening) { NexioText("再听一次") }
                    Button({close()},Modifier.weight(1f)) { NexioText("回到游戏") }
                }
            }
        }
    }
}
