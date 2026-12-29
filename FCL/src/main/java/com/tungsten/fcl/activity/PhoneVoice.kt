package com.tungsten.fcl.activity

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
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
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme

/** Private voice turns use this game's local conversation, never Minecraft's LAN chat. */
internal class PhoneVoice private constructor(private val host:JVMActivity, private val server:DialogServer) {
    companion object {
        @JvmStatic fun attach(host:JVMActivity):PhoneVoice? {
            val server=ChatSession.server ?: return null
            return PhoneVoice(host,server)
        }
    }
    private val ui=Handler(Looper.getMainLooper())
    private val prefs=host.getSharedPreferences("play_options",0)
    private val showButton=prefs.getBoolean("voice_button",true)
    private val read=prefs.getBoolean("read_aloud",true)
    private var foreground=false
    private var dead=false
    private var playing by mutableStateOf(false)
    private var open by mutableStateOf(false)
    private var listening by mutableStateOf(false)
    private var draft by mutableStateOf("")
    private var answer by mutableStateOf("")
    private var hint by mutableStateOf("")
    private var speechHint by mutableStateOf("")
    private var recognizer:SpeechRecognizer?=null
    private var engine:TextToSpeech?=null
    private var ready=false
    private var pending=""
    private val timeout=Runnable { if(listening) finishListening("没听清，请再说一次。") }
    private val permission=host.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (open && !dead) {
            if (granted) hint="麦克风已允许。点「说话」开始。"
            else hint="麦克风未开启，可以打字。"
        }
    }

    init {
        if (showButton) {
            val view=ComposeView(host).apply {
                translationX=resources.displayMetrics.heightPixels * 0.24f
                setContent {
                    if (playing || open) NexioTheme(isDark=true) {
                        Button({ open=true },Modifier.widthIn(min=68.dp)) { NexioText("语音") }
                        if(open) panel()
                    }
                }
            }
            host.addContentView(view,FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        if (read) server.onReply=java.util.function.Consumer { text ->
            ui.post { if (foreground && !dead && !listening && ChatSession.server===server) speak(text) }
        }
    }

    fun inWorld(value:Boolean) { if (showButton && playing!=value) playing=value }
    fun resume() { foreground=true }
    fun pause() {
        foreground=false
        if (listening) finishListening("已停止听写")
        pending=""
        engine?.stop()
    }
    fun destroy() {
        dead=true
        server.onReply=null
        pause()
        ui.removeCallbacksAndMessages(null)
        engine?.shutdown()
        engine=null
    }

    private fun send() {
        val text=draft.trim()
        if (text.isEmpty() || listening || ChatSession.server!==server) return
        val addressed=if (prefs.getBoolean("called",false) && !text.startsWith("Verity",true)) "Verity $text" else text
        answer=server.fromPhone(addressed)
        draft=""
        hint=""
        if (read) speak(answer)
    }

    private fun speak(text:String) {
        if (!foreground || dead || listening || text.isBlank()) return
        if (ready) {
            if (engine?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"verity")!=TextToSpeech.SUCCESS)
                speechHint="朗读失败，请检查离线中文语音包。"
            return
        }
        pending=text
        if (engine!=null) return
        speechHint="正在准备中文朗读…"
        try {
            engine=TextToSpeech(host.applicationContext) { status ->
                ui.post {
                    if (dead) return@post
                    val tts=engine ?: return@post
                    ready=runCatching {
                        if(status!=TextToSpeech.SUCCESS) return@runCatching false
                        val voice=tts.voices.orEmpty().filter { v ->
                            v.locale.language=="zh" && !v.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()
                        }.maxByOrNull { (if(it.locale.country=="CN") 1000 else 0) + it.quality }
                        voice!=null && tts.setVoice(voice)==TextToSpeech.SUCCESS
                    }.getOrDefault(false)
                    speechHint=if(ready) "" else "没有可用的离线中文声音，已保留文字。"
                    val last=pending
                    pending=""
                    if(ready) speak(last)
                }
            }
        } catch (_:RuntimeException) { speechHint="手机暂时无法朗读，仍可看文字。" }
    }

    private fun finishListening(message:String) {
        ui.removeCallbacks(timeout)
        val old=recognizer
        recognizer=null
        listening=false
        hint=message
        runCatching { old?.cancel() }
        runCatching { old?.destroy() }
    }

    private fun listen() {
        if (!open || !foreground || dead) return
        if (Build.VERSION.SDK_INT<31 || !runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(host) }.getOrDefault(false)) {
            hint="这台手机没有可用的离线听写。可以打字，或用键盘上的麦克风。"
            return
        }
        if(host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        pending=""
        engine?.stop()
        try {
            val task=SpeechRecognizer.createOnDeviceSpeechRecognizer(host)
            recognizer=task
            listening=true
            hint="正在准备麦克风…"
            task.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(params:Bundle?) { if (recognizer===task) hint="我在听，请说话。" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB:Float) {}
                override fun onBufferReceived(buffer:ByteArray?) {}
                override fun onEndOfSpeech() { if (recognizer===task) hint="正在识别…" }
                override fun onPartialResults(partialResults:Bundle?) {}
                override fun onEvent(eventType:Int,params:Bundle?) {}
                override fun onError(error:Int) {
                    if (recognizer!==task) return
                    finishListening(when(error) {
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                            "手机缺少离线普通话识别，请用文字。"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "请允许麦克风，或改用文字。"
                        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听清，请再说一次。"
                        else -> "离线听写暂不可用，可以打字。"
                    })
                }
                override fun onResults(results:Bundle?) {
                    if (recognizer!==task) return
                    val text=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    if (text.isNotBlank()) draft=text.take(160)
                    finishListening(if(text.isBlank()) "没听清，请再说一次。" else "确认文字后点「发送」。")
                }
            })
            ui.postDelayed(timeout,20000)
            task.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,"zh-CN")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
            })
        } catch (_:RuntimeException) { finishListening("无法开始离线听写，请用文字。") }
    }

    private fun close() {
        open=false
        finishListening("")
        pending=""
        engine?.stop()
    }

    @Composable private fun panel() {
        OverlayDialog(show=true,title="和 Verity 聊天",onDismissRequest={close()}) {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(answer.isNotEmpty()) NexioText(answer,style=NexioTheme.textStyles.body2)
                NexioText(hint.ifEmpty { "点「说话」开始离线听写，内容不会发给其他玩家。" },style=NexioTheme.textStyles.footnote1)
                if(speechHint.isNotEmpty()) NexioText(speechHint,style=NexioTheme.textStyles.footnote1)
                TextField(value=draft,onValueChange={draft=it},label="想对我说什么？",singleLine=true,maxLength=160,modifier=Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button({if(listening) finishListening("已取消听写") else listen()},Modifier.weight(1f)) { NexioText(if(listening) "取消" else "说话") }
                    Button({send()},Modifier.weight(1f),enabled=!listening && draft.isNotBlank(),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText("发送") }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(answer.isNotEmpty()) Button({speak(answer)},Modifier.weight(1f),enabled=!listening) { NexioText("再听一次") }
                    Button({close()},Modifier.weight(1f)) { NexioText("回到游戏") }
                }
            }
        }
    }
}
