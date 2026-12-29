package com.tungsten.fcl.activity

import android.Manifest
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.card.Card
import org.lwjgl.glfw.CallbackBridge
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import cn.songxu.download.Transfer
import kotlinx.coroutines.delay

/** Local voice only. Automatic turns require a separate opt-in and a live game session. */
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
    private var focused=false
    private var automatic by mutableStateOf(showButton && prefs.getBoolean("hands_free",false))
    private var running by mutableStateOf(false)
    private var caption by mutableStateOf("")
    private var status by mutableStateOf("")
    private var requestedAuto=false
    private var failed by mutableStateOf(false)
    private val called=prefs.getBoolean("called",false)
    private data class Pending(val line:LocalDialogue.Line, val at:Long)
    private val pending=ArrayDeque<Pending>() // UI thread only
    @Volatile private var queued=false
    private var delivering=false
    private var lastReceived:Pending?=null
    private val hideCaption=Runnable { caption="" }
    private val startWhenStable=Runnable { if(canStart()) startLoop() }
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
    private var recognizer=0L // owned exclusively by OfflineVoice, including disposal
    private val am=host.getSystemService(android.app.ActivityManager::class.java)
    @Volatile private var trimRequested=false
    private fun tight():Boolean {
        val info=android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return am.isLowRamDevice || info.lowMemory || info.availMem-info.threshold < (384L shl 20)
    }
    private val dropRecognizer=Runnable {
        if(recognizer!=0L) {
            VoiceNative.disposeRecognizer(recognizer)
            recognizer=0L
        }
    }
    private fun transcribe(pcm:ShortArray,n:Int,continuous:Boolean):String? {
        io.removeCallbacks(dropRecognizer)
        val limited=trimRequested || tight()
        if(limited) unload.run()
        var keep=false
        return try {
            if(recognizer==0L) recognizer=VoiceNative.createRecognizer(files.root.absolutePath)
            if(recognizer==0L) return null
            val text=VoiceNative.decode(recognizer,pcm,n)
            keep=continuous && text!=null && !limited && !trimRequested && !tight()
            text
        } finally {
            if(keep) io.postDelayed(dropRecognizer,15000) else dropRecognizer.run()
        }
    }
    fun trimVoiceMemory() {
        trimRequested=true
        io.post(unload)
    }
    private val unload=Runnable {
        trimRequested=false
        dropRecognizer.run()
        if(engine!=0L) {
            VoiceNative.dispose(engine)
            engine=0L
        }
    }
    private val permission=host.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val start=requestedAuto
        requestedAuto=false
        if(open && !dead) {
            if(granted && start) enableAuto()
            else hint=if(granted) "已允许。点「说话」开始。" else "麦克风未开启，可以打字。"
        }
    }

    init {
        if(showButton) {
            val view=ComposeView(host).apply {
                setContent {
                    if(playing || open) NexioTheme(isDark=true) {
                        // Match FCL's 164 x 112 keys and top row, relative to the short edge.
                        val screenHeight=LocalConfiguration.current.screenHeightDp.dp
                        val density=LocalDensity.current
                        val height=screenHeight*0.112f
                        val width=screenHeight*0.164f
                        val live=running || (automatic && !failed && hasMic() &&
                            server.inWorld && (ready || files.installed()))
                        val ink=if(live) Color(0xFFBEFFE2) else Color(0xFFF4FAFF)
                        SideEffect {
                            translationX=with(density) { (screenHeight*0.24f).toPx() }
                        }
                        Button({
                            if(live) {
                                disableAuto()
                            } else {
                                if(delivering) stopLoop()
                                open=true
                                syncLoop()
                                if(!ready && files.installed()) install()
                            }
                        },modifier=Modifier.displayCutoutPadding().padding(top=screenHeight*0.022f)
                            .size(width,height)
                            .border(1.dp,if(live) Color(0xFA68F3B5) else Color(0x94EBF8FF),CircleShape),
                            minWidth=0.dp,minHeight=0.dp,cornerRadius=height/2f,
                            insideMargin=PaddingValues(0.dp),
                            colors=ButtonDefaults.buttonColors(
                                color=if(live) Color(0xD907563D) else Color(0xA80B1520),
                                contentColor=ink)) {
                            val fontSize=with(density) { (height*0.34f).toSp() }
                            NexioText(if(live) "关麦" else "开麦",color=ink,
                                style=NexioTheme.textStyles.body2.copy(fontSize=fontSize,lineHeight=fontSize*1.3f))
                        }
                        if(open) panel()
                    }
                }
            }
            host.addContentView(view,FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        if(showButton || read) {
            // Separate, non-clickable subtitle layer leaves the camera controls available.
            val subtitles=ComposeView(host).apply {
                setContent {
                    if(playing && !open && (caption.isNotEmpty() || status.isNotEmpty())) NexioTheme(isDark=true) {
                        Card(Modifier.widthIn(max=340.dp)) {
                            Column(Modifier.padding(horizontal=12.dp,vertical=5.dp)) {
                                if(status.isNotEmpty()) NexioText(status,style=NexioTheme.textStyles.footnote1,
                                    color=NexioTheme.colorScheme.onSurfaceVariantSummary)
                                if(caption.isNotEmpty()) NexioText(caption,style=NexioTheme.textStyles.body2,
                                    color=NexioTheme.colorScheme.onBackground)
                            }
                        }
                    }
                }
            }
            val bounds=FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            bounds.topMargin=(host.resources.displayMetrics.density*54).toInt()
            host.addContentView(subtitles,bounds)
        }
        server.onWorldChanged=Runnable {
            val entered=server.inWorld
            ui.post { if(!dead) { if(!entered) stopLoop() else syncLoop() } }
        }
        if(read) server.onReply=java.util.function.Consumer { line -> ui.post { receive(line) } }
    }

    private fun receive(line:LocalDialogue.Line) {
        if(!foreground || dead || open || !server.inWorld || ChatSession.server!==server ||
            line.speech().isBlank() || (!ready && !files.installed())) return
        val now=SystemClock.elapsedRealtime()
        val last=lastReceived
        if(last!=null && last.line==line && now-last.at<2000) return
        val entry=Pending(line,now)
        lastReceived=entry
        if(pending.size>=3) pending.removeFirst()
        pending.addLast(entry)
        queued=true
        if(!ready) install() else if(!running) syncLoop()
    }

    // Called only before opening AudioRecord or when the hands-free loop is stopped.
    private fun playPending():Boolean {
        if(delivering) return true
        if(!ready || !foreground || !focused || !playing || open || dead || !server.inWorld ||
            listening || ChatSession.server!==server) return false
        while(pending.isNotEmpty()) {
            val entry=pending.removeFirst()
            queued=pending.isNotEmpty()
            if(SystemClock.elapsedRealtime()-entry.at>20000) continue
            delivering=true
            ui.removeCallbacks(hideCaption)
            caption=entry.line.subtitle()
            speak(entry.line) { ok ->
                delivering=false
                status=""
                ui.postDelayed(hideCaption, if(ok) 2000L else 5500L)
                if(running) listenAgain(350) else syncLoop()
            }
            return true
        }
        return false
    }

    fun inWorld(value:Boolean) {
        if(playing!=value) {
            playing=value
            syncLoop()
        }
    }
    fun focus(value:Boolean) {
        focused=value
        syncLoop()
    }
    fun resume() {
        foreground=true
        focused=host.hasWindowFocus()
        syncLoop()
    }

    private fun hasMic()=host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED

    private fun enableAuto() {
        if(!server.inWorld) {
            hint="还没连接到世界，稍后再试。仍可单次听写。"
            return
        }
        if(!hasMic()) {
            requestedAuto=true
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        prefs.edit().putBoolean("hands_free",true).apply()
        automatic=true
        failed=false
        close()
    }

    private fun disableAuto() {
        automatic=false
        prefs.edit().putBoolean("hands_free",false).apply()
        stopLoop()
    }

    private fun canStart()=automatic && !dead && !failed && foreground && focused && playing &&
        !open && server.inWorld && ChatSession.server===server && hasMic() && CallbackBridge.isGrabbing()

    private fun syncLoop() {
        ui.removeCallbacks(startWhenStable)
        if(!canStart()) {
            if(running || (delivering && (!playing || !focused || !foreground || !server.inWorld))) stopLoop()
            else if(queued && !delivering) playPending()
            return
        }
        if(!running && !delivering) ui.postDelayed(startWhenStable,350)
    }

    private fun stopLoop() {
        ui.removeCallbacks(startWhenStable)
        ui.removeCallbacks(hideCaption)
        running=false
        pending.clear()
        lastReceived=null
        queued=false
        delivering=false
        cancelTurn()
        status=""
        caption=""
        io.post(unload)
    }

    private fun startLoop() {
        if(running || !canStart()) return
        if(!ready) {
            if(files.installed() && job==null) install()
            return
        }
        running=true
        listenAgain(0)
    }

    private fun listenAgain(delay:Long) {
        if(!running || !canStart()) { stopLoop(); return }
        val id=++turn
        status="准备听你说话…"
        ui.postDelayed({
            if(id==turn && running) {
                if(!canStart()) stopLoop() else if(!playPending()) captureNext(id)
            }
        },delay)
    }

    private fun captureNext(id:Int) {
        // Every handoff rechecks the session so an old decoder cannot reply after mute.
        io.post {
            fun live()=turn==id && server.inWorld && ChatSession.server===server && CallbackBridge.isGrabbing()
            if(turn!=id) return@post
            val result=runCatching {
                HandsFreeCapture.capture(
                    active={live()},
                    listening={ui.post { if(turn==id) status=if(called) "免提中 · 先叫「黄豆」" else "免提中 · 我在听" }},
                    decoding={ui.post { if(turn==id) status="正在听写…" }},
                    idle={unload.run()},
                    pressure={trimRequested},
                    yieldToSpeech={queued},
                    recognize={pcm,n-> transcribe(pcm,n,true)}
                )
            }
            ui.post decoded@{
                if(turn!=id) return@decoded
                if(!canStart()) { stopLoop(); return@decoded }
                if(result.isFailure || result.getOrNull()==null) {
                    failed=true
                    stopLoop()
                    status="免提已暂停，点「开麦」重试"
                    return@decoded
                }
                val raw=result.getOrNull().orEmpty().filterNot { it.isWhitespace() }.take(160)
                val named=raw.startsWith("黄豆") || raw.startsWith("Verity",true)
                if(raw.none { it.isLetterOrDigit() } || (called && !named)) {
                    listenAgain(100)
                    return@decoded
                }
                val text=when {
                    raw.startsWith("黄豆") -> raw.drop(2).trimStart('，',',','。')
                    raw.startsWith("Verity",true) -> raw.drop(6).trimStart('，',',','。')
                    else -> raw
                }.ifBlank { "在吗" }
                val line=server.fromPhone(text)
                answer=line
                ui.removeCallbacks(hideCaption)
                caption=line.subtitle()
                val done={ ok:Boolean ->
                    if(running) {
                        ui.postDelayed(hideCaption,if(read && ok) 2000L else 5500L)
                        listenAgain(if(read && ok) 350L else 250L)
                    }
                }
                if(read && line.speech().isNotBlank()) speak(line,done) else done(false)
            }
        }
    }
    private fun cancelTurn() {
        turn++
        listening=false
        decoding=false
        hint=""
    }
    fun pause() {
        foreground=false
        stopLoop()
    }
    fun destroy() {
        dead=true
        server.onReply=null
        server.onWorldChanged=null
        job?.stop()
        pause()
        worker.quitSafely()
        ui.removeCallbacksAndMessages(null)
    }

    private fun install() {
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
                if(ok) syncLoop()
                else if(automatic && !open) {
                    failed=true
                    status="语音准备失败，点「开麦」重试"
                }
                if(ok && foreground && turn==id && read && open && !automatic) answer?.let { speak(it) }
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

    private fun speak(line:LocalDialogue.Line, finished:((Boolean)->Unit)?=null) {
        if(!foreground || dead || listening || !ready || line.speech().isBlank()) { finished?.invoke(false); return }
        val id=++turn
        hint="黄豆正在准备回答…"
        if(running) status="黄豆在想…"
        io.post {
            if(id!=turn) return@post
            io.removeCallbacks(unload)
            val ok=runCatching {
                if(trimRequested || tight()) dropRecognizer.run()
                if(engine==0L) engine=VoiceNative.create(files.ryan.absolutePath)
                check(engine!=0L)
                val rate=IntArray(1)
                val audio=checkNotNull(VoiceNative.render(engine,line.speech(),rate))
                if(id==turn) play(id,audio,rate[0])
            }.isSuccess
            io.postDelayed(unload,30000)
            ui.post {
                if(turn==id) {
                    hint=if(ok) "" else "暂时无法播放原声，可以看文字。"
                    finished?.invoke(ok)
                }
            }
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
            ui.post { if(turn==id) {
                hint="黄豆在说话…"
                if(running) status="黄豆"
            } }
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
        return transcribe(pcm,n,false)
    }

    private fun close() {
        open=false
        requestedAuto=false
        status=""
        cancelTurn()
        syncLoop()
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
                if(ready && !listening) {
                    NexioText("同意后，每次进入世界自动开麦。说完停一下就会回复，旁人的话也可能被听到。仅在本机处理，不保存录音，不发到公屏。点「关麦」可取消自动开启。",
                        style=NexioTheme.textStyles.footnote1)
                    Button({enableAuto()},Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColorsPrimary()) {
                        NexioText("同意并开启免提")
                    }
                }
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
