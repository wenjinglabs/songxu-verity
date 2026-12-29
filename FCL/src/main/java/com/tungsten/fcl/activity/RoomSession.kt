package com.tungsten.fcl.activity

import android.app.Activity
import android.content.*
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import com.tungsten.fcl.terracotta.TerracottaNodeList
import kotlinx.coroutines.*
import net.burningtnt.terracotta.TerracottaAndroidAPI as Api
import org.json.JSONObject
import java.util.concurrent.Executors

internal class RoomFailure(val reason:String):Exception(reason)

/** One room for the foreground game. Serialise blocking calls; JNI VPN requests must run independently. */
internal object RoomSession {
    private val ui=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var initialized=false
    private var owner:JVMActivity?=null
    private var plan:RoomPlan?=null
    private var running:Job?=null
    private var request:Api.VpnServiceRequest?=null
    private var visible by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var invite by mutableStateOf("")
    private var live by mutableStateOf(false)
    private var copied by mutableStateOf(false)
    private var pending=false
    private var generation=0
    @Volatile private var token=0

    suspend fun validate(context:Context, choice:RoomPlan) = withContext(worker) {
        try {
            if(choice.provider==RoomProvider.SONGXU) return@withContext
            if (!initialized) {
                val lib=RoomFiles.binary(context)
                check(RoomFiles.verified(lib))
                Api.initialize(context.applicationContext, {
                    val req=Api.getPendingVpnServiceRequest()
                    val id=token
                    ui.post { requireVpn(id,req) }
                },lib)
                initialized=true
            }
            if (choice.invitation!=null && Api.parseRoomCode(choice.invitation)==null)
                throw RoomFailure("邀请码不对，请在「好友联机」里重新填写。")
        } catch(e:RoomFailure) { throw e }
          catch(e:CancellationException) { throw e }
          catch(e:LinkageError) { throw RoomFailure("这台手机暂时无法加载陶瓦，可以切回单人游戏。") }
          catch(e:Exception) { throw RoomFailure("陶瓦暂时无法启动，请重新打开应用或改玩单人。") }
    }

    @JvmStatic fun launchArgument():String? = runCatching {
        MainActivity.getInstance().friends?.takeIf { it.provider==RoomProvider.SONGXU }?.argument()
    }.getOrNull()

    @JvmStatic fun hasPlan()=plan!=null

    @JvmStatic fun attach(activity:JVMActivity) {
        val host=runCatching { MainActivity.getInstance() }.getOrNull() ?: return
        val next=host.friends ?: return
        if (!initialized && next.provider==RoomProvider.TERRA) return
        host.friends=null
        owner=activity
        plan=next
        pending=true
        visible=false
        invite=""
        copied=false
        val overlay=ComposeView(activity).apply {
            setContent { if(visible) NexioTheme(isDark=true) { RoomDialog() } }
        }
        activity.addContentView(overlay,LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT))
    }

    @JvmStatic fun resume(activity:JVMActivity) {
        if (owner!==activity || !pending) return
        pending=false
        start(activity)
    }

    private fun start(activity:JVMActivity) {
        val next=plan ?: return
        val id=++generation
        live=true
        invite=""
        copied=false
        message="正在连接"+next.provider.label+"…"
        val name=activity.intent.getStringExtra("TERRACOTTA_PLAYER")
        running=scope.launch {
            try {
                if(next.provider==RoomProvider.SONGXU) {
                    SongxuRoom.run(activity,next,name ?: throw RoomFailure("请先选择游戏角色。")) { hint, code, popup ->
                        if (generation==id) {
                            invite=code
                            message=hint
                            if(popup) visible=true
                        }
                    }
                    return@launch
                }
                withContext(worker) {
                    token=id
                    val nodes=TerracottaNodeList.fetch().map { it.toString() }
                    ensureActive()
                    if (next.invitation==null) Api.setScanning(null,name,nodes)
                    else if (!Api.setGuesting(next.invitation,name,nodes)) throw RoomFailure("邀请码无效。")
                }
                var previous=""
                var joined=false
                val start=android.os.SystemClock.elapsedRealtime()
                while (isActive && generation==id) {
                    val state=withContext(worker) { JSONObject(Api.getState()) }
                    val phase=state.getString("state")
                    if (phase=="waiting" && (previous.isNotEmpty() || android.os.SystemClock.elapsedRealtime()-start>5000))
                        throw RoomFailure("联机已结束。")
                    if (phase=="exception") throw RoomFailure("暂时连不上。请检查网络和邀请码，确认房主仍在世界中。")
                    if (phase!="waiting" && phase!=previous) {
                        previous=phase
                        message=when (phase) {
                            "host-scanning" -> "进入单人世界，点 Esc → 对局域网开放 → 开启。邀请码会自动显示。"
                            "host-starting" -> "正在创建房间…"
                            "guest-starting","guest-connecting" -> "正在加入朋友的房间…"
                            "host-ok" -> {
                                invite=state.getString("room")
                                copied=false
                                joined=true
                                visible=true
                                "房间已创建。把邀请码发给信任的朋友。"
                            }
                            "guest-ok" -> {
                                joined=true
                                visible=true
                                "已加入房间。点「多人游戏」，刷新列表，进入陶瓦联机大厅。"
                            }
                            else -> "正在连接陶瓦…"
                        }
                    }
                    if (!joined && next.invitation!=null && android.os.SystemClock.elapsedRealtime()-start>120000)
                        throw RoomFailure("连接超时，请确认房主已经开放世界。")
                    delay(if(joined) 1500 else 550)
                }
            } catch (e:CancellationException) { throw e }
              catch (e:Exception) { if(generation==id) fail((e as? RoomFailure)?.reason ?: "联机中断，请检查网络后重试。") }
              catch (e:LinkageError) { if(generation==id) fail("陶瓦没有启动，可继续单人游戏。") }
        }
    }

    private fun requireVpn(id:Int, req:Api.VpnServiceRequest) {
        val activity=owner
        if (id!=generation || !live || activity==null || activity.isFinishing ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            req.reject()
            if (id==generation && live) fail("请回到游戏后再试。")
            return
        }
        request=req
        fun authorized(ok:Boolean) {
            if (generation!=id || request!==req) return
            if(!ok) { fail("未允许 VPN，仍可继续单人游戏。"); return }
            try {
                activity.startForegroundService(Intent(activity,RoomVpnService::class.java).putExtra("room",id))
            } catch(e:RuntimeException) { fail("暂时不能启动联机，请回到游戏后重试。") }
        }
        ui.postDelayed({ if(request===req && generation==id) fail("授权超时，请重试。") },25000)
        try {
            val consent=VpnService.prepare(activity)
            if (consent==null) authorized(true)
            else activity.startActivityForResult(consent) { result -> authorized(result.resultCode==Activity.RESULT_OK) }
        } catch(e:RuntimeException) { fail("系统无法提供 VPN，请检查手机设置。") }
    }

    fun take(id:Int):Api.VpnServiceRequest? {
        if(!live || generation!=id) return null
        return request.also { request=null }
    }

    fun lost(id:Int) {
        if (id==generation && live) fail("联机已断开，请确认没有其他 VPN 正在使用。")
    }

    private fun fail(text:String) {
        stop()
        message=text
        visible=owner!=null
    }

    private fun stop() {
        ++generation
        running?.cancel()
        running=null
        request?.reject()
        request=null
        invite=""
        visible=false
        if(live) {
            live=false
            if (plan?.provider==RoomProvider.TERRA) {
            owner?.let { it.stopService(Intent(it,RoomVpnService::class.java)) }
            scope.launch(worker) { runCatching { Api.setWaiting() }; token=0 }
            }
        }
    }

    @JvmStatic fun show() { if(owner!=null) visible=true }
    @JvmStatic fun detach(activity:JVMActivity) {
        if(owner!==activity) return
        stop()
        pending=false
        plan?.takeIf { it.provider==RoomProvider.SONGXU }?.portFile?.delete()
        plan=null
        owner=null
    }

    @Composable private fun RoomDialog() {
        val host=owner ?: return
        val key=if(plan?.provider==RoomProvider.SONGXU) "联机码" else "邀请码"
        OverlayDialog(show=true,title=plan?.provider?.label ?: "好友联机",onDismissRequest={visible=false}) {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                NexioText(message,style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onSurface)
                if(invite.isNotBlank()) {
                    NexioText(invite,style=NexioTheme.textStyles.title3,color=NexioTheme.colorScheme.onSurface)
                    Button({
                        host.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(key,invite))
                        copied=true
                    },Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColorsPrimary()) { NexioText(if(copied) "已复制" else "复制"+key) }
                }
                Button({visible=false},Modifier.fillMaxWidth()){ NexioText("回到游戏") }
                if(live) Button({stop();message="联机已断开。"},Modifier.fillMaxWidth()) { NexioText(if(plan?.invitation==null) "关闭房间" else "退出房间") }
                else Button({visible=false;start(host)},Modifier.fillMaxWidth()){NexioText("重新连接")}
            }
        }
    }
}
