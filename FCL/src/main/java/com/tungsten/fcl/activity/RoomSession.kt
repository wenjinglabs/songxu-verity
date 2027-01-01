package com.tungsten.fcl.activity

import android.app.Activity
import android.content.*
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import com.haooz.nexioui.theme.NexioTheme
import com.tungsten.fcl.terracotta.TerracottaNodeList
import kotlinx.coroutines.*
import net.burningtnt.terracotta.TerracottaAndroidAPI as Api
import org.json.JSONObject
import java.util.concurrent.Executors

internal class RoomFailure(val reason:String, val stage:String="room", val transient:Boolean=false):Exception(reason)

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
    private var foreground by mutableStateOf(false)
    private var allowPublish by mutableStateOf(false)
    private var guestPort by mutableIntStateOf(0)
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

    fun hud(): Triple<String,String,String> {
        val room = plan ?: return Triple("", "", "")
        val phase = when {
            !live -> "offline"
            room.invitation != null -> if (foreground && guestPort > 0) "join" else "guest"
            invite.isNotBlank() -> "ready"
            foreground && allowPublish -> "publish"
            else -> "host"
        }
        val payload = when (phase) {
            "ready" -> invite
            "join" -> guestPort.toString()
            else -> ""
        }
        return Triple(room.provider.label, phase, payload)
    }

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
    }

    // Bind the plan before the sidebar is created, mount the controls after the game view.
    @JvmStatic fun mount(activity:JVMActivity) {
        if (owner !== activity) return
        val overlay=ComposeView(activity).apply {
            setContent { if(visible) NexioTheme(isDark=true) { RoomDialog() } }
        }
        activity.addContentView(overlay,LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT))
    }

    @JvmStatic fun pause(activity:JVMActivity) {
        if (owner===activity) foreground=false
    }

    @JvmStatic fun resume(activity:JVMActivity) {
        if (owner!==activity) return
        foreground=true
        if (!pending) return
        pending=false
        start(activity)
    }

    private fun start(activity:JVMActivity) {
        val next=plan ?: return
        val id=++generation
        allowPublish=false
        guestPort=0
        live=true
        invite=""
        copied=false
        message="正在连接"+next.provider.label+"…"
        val name=activity.intent.getStringExtra("TERRACOTTA_PLAYER")
        running=scope.launch {
            try {
                if(next.provider==RoomProvider.SONGXU) {
                    SongxuRoom.run(activity,next,name ?: throw RoomFailure("请先选择游戏角色。")) { hint, code, popup, port ->
                        if (generation==id) {
                            guestPort=port
                            allowPublish=next.invitation==null && code.isEmpty()
                            invite=code
                            message=hint
                            if(popup && code.isNotBlank()) visible=!GameHud.connected
                            else if(popup) android.widget.Toast.makeText(activity,hint,android.widget.Toast.LENGTH_LONG).show()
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
                    allowPublish=next.invitation==null && phase=="host-scanning"
                    guestPort=if (next.invitation!=null && phase=="guest-ok") RoomEndpoint.port(state.optString("url")) else 0
                    if (phase!="waiting" && phase!=previous) {
                        previous=phase
                        message=when (phase) {
                            "host-scanning" -> "进入单人世界后自动开放。在「菜单 → 邀请好友」复制邀请码。"
                            "host-starting" -> "正在创建房间…"
                            "guest-starting","guest-connecting" -> "正在加入朋友的房间…"
                            "host-ok" -> {
                                invite=state.getString("room")
                                copied=false
                                joined=true
                                visible=!GameHud.connected
                                "房间已创建。把邀请码发给信任的朋友。"
                            }
                            "guest-ok" -> {
                                joined=true
                                if (guestPort==0) {
                                    android.widget.Toast.makeText(activity,"请从「多人游戏」进入陶瓦联机大厅",android.widget.Toast.LENGTH_LONG).show()
                                }
                                "陶瓦已连接。若未自动进入，请在「多人游戏」中刷新并进入陶瓦联机大厅。"
                            }
                            else -> "正在连接陶瓦…"
                        }
                    }
                    if (!joined && next.invitation!=null && android.os.SystemClock.elapsedRealtime()-start>120000)
                        throw RoomFailure("连接超时，请确认房主已经开放世界。")
                    delay(if(joined) 1500 else 550)
                }
            } catch (e:CancellationException) { throw e }
              catch (e:Exception) { if(generation==id) fail((e as? RoomFailure)?.reason ?: "联机中断，请检查网络后重试。",
                  (e as? RoomFailure)?.stage?.takeUnless { it=="room" }) }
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

    private fun fail(text:String, stage:String?=null) {
        val reason=stage ?: when {
            "VPN" in text -> "vpn"
            "联机码" in text || "邀请码" in text -> "code"
            "超时" in text -> "timeout"
            "网络" in text -> "network"
            "房间" in text -> "room"
            else -> "transport"
        }
        cn.songxu.download.Support.event("room_error",(plan?.provider?.name ?: "unknown")+"_"+reason)
        stop()
        message=text
        visible=owner!=null
    }

    private fun stop() {
        ++generation
        allowPublish=false
        guestPort=0
        plan?.guest?.clear()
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
        foreground=false
        plan?.takeIf { it.provider==RoomProvider.SONGXU }?.portFile?.delete()
        plan=null
        owner=null
    }

    @Composable private fun RoomDialog() {
        val host=owner ?: return
        val key=if(plan?.provider==RoomProvider.SONGXU) "联机码" else "邀请码"
        RoomPanel(plan?.provider?.label ?: "好友联机",message,invite,key,live,plan?.invitation==null,copied,
            close={visible=false},
            copy={
                host.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(key,invite))
                copied=true
            },
            disconnect={val hosting=plan?.invitation==null;stop();message=if(hosting) "房间已关闭。请退出世界以停止局域网共享。" else "联机已断开。"},
            retry={visible=false;start(host)})
    }
}
