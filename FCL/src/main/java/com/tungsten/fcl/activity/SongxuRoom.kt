package com.tungsten.fcl.activity

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.buffer
import okio.source
import java.io.*
import java.net.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The launcher only ever opens the current integrated server or the loopback guest port. */
internal object SongxuRoom {
    private val local=InetAddress.getByName("127.0.0.1")
    private val http=OkHttpClient.Builder().pingInterval(15,TimeUnit.SECONDS)
        .connectTimeout(8,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private fun endpoint(duo:Boolean)=Request.Builder()
        .url(if(duo) "wss://106.53.68.77/huangdou/duo/v1" else "wss://47.95.2.53:31127/room/v1").build()
    internal class Wire(val hello:String, val duo:Boolean):WebSocketListener(),Closeable {
        private val events=Channel<Any>(256)
        private val queued=AtomicInteger()
        private val socket=http.newWebSocket(endpoint(duo),this)
        @Volatile private var opened=false
        override fun onOpen(webSocket:WebSocket,response:Response) {
            opened=true
            if (!webSocket.send(hello)) events.close()
        }
        override fun onMessage(webSocket:WebSocket,text:String) {
            if(text.length>100 || events.trySend(text).isFailure) close()
        }
        override fun onMessage(webSocket:WebSocket,bytes:ByteString) {
            if(bytes.size !in 1..2097151 || queued.addAndGet(bytes.size)>8*1024*1024 || events.trySend(bytes).isFailure) close()
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(code,null);events.close() }
        override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) {
            events.close(connectionFailure(t, response?.code, opened))
        }
        override fun close(){events.close();socket.cancel()}
        fun checkOpen(){
            val event=events.tryReceive()
            if (event.isClosed) lost(event.exceptionOrNull())
            event.getOrNull()?.let { interpret(it) }
        }
        private fun lost(cause:Throwable?=null):Nothing {
            throw cause as? RoomFailure ?: connectionFailure(null,null,opened)
        }
        private fun interpret(v:Any):Any {
            if(v is ByteString) queued.addAndGet(-v.size)
            when(v){
                "MISSING"->throw RoomFailure("没找到房间，请核对联机码，确认房主没有退出。")
                "FULL"->throw RoomFailure("房间已满，请等朋友退出后再试。")
                "NAME"->throw RoomFailure("你和房主重名了，请回首页换个角色。")
                "BUSY"->throw RoomFailure(if (duo) "双人备用线路正在使用，请稍后再试或改用普通房间。" else "联机繁忙。只有两个人玩时，可以回去选择双人备用线路。")
                "UPDATE"->throw RoomFailure("请到「设置 → 软件更新」更新后再用嵩序联机，也可以改用陶瓦联机。")
                "PREMIUM"->throw RoomFailure("嵩序联机限免已结束。可在「我的」查看月卡，或改用陶瓦联机。")
                "END"->throw RoomFailure("连接已结束，请确认双方使用同一版嵩序黄豆。")
            }
            return v
        }
        suspend fun next():Any {
            val event=events.receiveCatching()
            return interpret(event.getOrNull() ?: lost(event.exceptionOrNull()))
        }
        suspend fun send(data:ByteString){
            while(socket.queueSize()>1024*1024) delay(12)
            if(!socket.send(data)) lost()
        }
    }

    // Only fixed diagnostic categories leave the transport. Do not log room codes, names or URLs.
    internal fun connectionFailure(t:Throwable?, status:Int?, opened:Boolean): RoomFailure = when {
        t is javax.net.ssl.SSLException -> RoomFailure("安全连接失败。请检查手机日期和时间，或切换网络。","tls")
        status!=null -> RoomFailure("中继未接受连接（HTTP $status）。请稍后重试。","http",status in 500..599)
        t is SocketTimeoutException -> RoomFailure("连接中继超时，请切换网络后重试。","timeout",true)
        t is ConnectException || t is NoRouteToHostException ->
            RoomFailure("无法连接中继，请切换 Wi-Fi 或移动网络后重试。","unreachable",true)
        !opened -> RoomFailure("未连上嵩序中继，请切换网络后重试。","handshake",true)
        else -> RoomFailure("与嵩序中继的连接已中断，请重新连接。","closed",true)
    }

    // Hold the very same READY socket across the launcher -> game handoff.
    // A second JOIN would occupy another guest slot and could fill a two-player room.
    internal class Reservation {
        private var held:Wire?=null
        private var expiry:Job?=null
        @Synchronized fun clear() { take()?.close() }
        @Synchronized fun take():Wire? {
            expiry?.cancel()
            expiry=null
            return held.also { held=null }
        }
        @Synchronized fun hold(wire:Wire,scope:CoroutineScope) {
            clear()
            held=wire
            expiry=scope.launch {
                delay(90_000)
                synchronized(this@Reservation) { if (held===wire) clear() }
            }
        }
    }

    private val expiryScope=CoroutineScope(Dispatchers.Default+SupervisorJob())

    private suspend fun join(hello:String,duo:Boolean):Wire {
        val wire=Wire(hello,duo)
        try {
            val reply=withTimeoutOrNull(10_000) { wire.next() }
                ?: throw RoomFailure("等待房间确认超时，请检查网络后重试。","ready_timeout",true)
            if (reply!="READY") throw RoomFailure("房间响应异常，请检查双方组件版本。","reply")
            return wire
        } catch(e:Throwable) { wire.close(); throw e }
    }

    private fun guestHello(plan:RoomPlan,name:String,id:String):String {
        val pin=checkNotNull(plan.invitation).takeLast(8)
        if (!pin.matches(Regex("[A-HJ-NP-Z2-9]{8}"))) throw RoomFailure("请重新填写完整的联机码。","code")
        if (!name.matches(Regex("[A-Za-z0-9_]{3,16}"))) throw RoomFailure("请使用 3 到 16 位英文、数字或下划线作为游戏名。","player")
        return "JOIN2 $pin $name $id"
    }

    suspend fun prepareGuest(ctx:Context,plan:RoomPlan,name:String) {
        plan.guest.clear()
        try {
            withContext(Dispatchers.IO) {
                val hello=guestHello(plan,name,installation(ctx))
                retryTransport { plan.guest.hold(join(hello,plan.duo),expiryScope) }
            }
        } catch (e:Throwable) { plan.guest.clear(); throw e }
    }

    private suspend fun retryTransport(action:suspend ()->Unit) {
        repeat(3) { attempt ->
            try { action(); return }
            catch (e:RoomFailure) {
                if (!e.transient || attempt==2) throw e
                delay(650L shl attempt)
            }
        }
    }

    private suspend fun notify(callback:(String,String,Boolean,Int)->Unit,hint:String,code:String="",popup:Boolean=false,port:Int=0) =
        withContext(Dispatchers.Main.immediate){callback(hint,code,popup,port)}

    private fun installation(ctx:Context):String {
        val idFile=File(ctx.noBackupFilesDir,"room-install-id")
        return idFile.takeIf{ it.isFile }?.readText()?.takeIf { it.matches(Regex("[a-f0-9]{32}")) }
            ?: UUID.randomUUID().toString().replace("-","").also { idFile.writeText(it) }
    }

    suspend fun run(ctx:Context,plan:RoomPlan,name:String,callback:(String,String,Boolean,Int)->Unit)=withContext(Dispatchers.IO){
        val id=installation(ctx)
        val pin=plan.invitation?.takeLast(8)
        if(pin==null){
            notify(callback,"进入单人世界后自动开放。在「菜单 → 邀请好友」复制联机码。")
            val port=withTimeoutOrNull(30*60*1000L){
                var value:Int?=null
                while(value==null){delay(700);value=readPort(plan.portFile)}
                value
            } ?: throw RoomFailure("等候超时。开放世界后可在这里重新连接。")
            host(plan.portFile,port,"$name $id",plan.duo,callback)
        } else {
            try {
                val hello=guestHello(plan,name,id)
                var accepted=false
                retryTransport {
                    val held=plan.guest.take()
                    val connection=if (held!=null && held.hello==hello && held.duo==plan.duo) held
                        else { held?.close(); join(hello,plan.duo) }
                    try {
                        connection.use { wire ->
                            wire.checkOpen()
                            ServerSocket(0,1,local).use { entrance->
                                entrance.soTimeout=500
                                plan.portFile.writeText(entrance.localPort.toString())
                                notify(callback,"已连接，正在自动加入。手动加入请只选「嵩序房间」，不要选局域网世界。",port=entrance.localPort)
                                while(isActive){
                                    wire.checkOpen()
                                    val socket=try{entrance.accept()}catch(_:SocketTimeoutException){continue}
                                    accepted=true
                                    socket.use {
                                        plan.portFile.delete()
                                        bridge(socket,wire,false)
                                    }
                                    break
                                }
                            }
                        }
                    } catch (e:RoomFailure) {
                        // Never reconnect or replay after the game has started sending data.
                        if (accepted) throw RoomFailure(e.reason,e.stage)
                        plan.portFile.delete()
                        if (e.transient) notify(callback,"连接中断，正在重新连接…")
                        throw e
                    }
                }
                throw RoomFailure("已退出嵩序房间，需要时可以重新连接。")
            } finally { plan.portFile.delete() }
        }
    }

    private fun readPort(file:File)=runCatching { file.readText().toInt().takeIf{it in 1..65535} }.getOrNull()

    private suspend fun host(file:File,port:Int,identity:String,duo:Boolean,callback:(String,String,Boolean,Int)->Unit)=coroutineScope {
        Wire("HOST2 $identity",duo).use { control->
            val reply=control.next() as String
            check(reply.matches(Regex("ROOM [A-HJ-NP-Z2-9]{8}")))
            val pin=reply.substringAfter(' ').chunked(4).joinToString("-")
            if (duo) notify(callback,"双人房已开好。请让朋友更新后输入含 2P 的完整联机码。","2P-$pin",true)
            else notify(callback,"房间已开好。请把联机码发给信任的朋友。",pin,true)
            while(isActive){
                if(readPort(file)!=port) throw RoomFailure("世界已关闭，联机码已失效。")
                val ticket=withTimeoutOrNull(750){control.next()} as? String ?: continue
                check(ticket.matches(Regex("OPEN [A-Za-z0-9]{32}")))
                launch {
                    try{
                        Socket().use { game->
                            game.connect(InetSocketAddress(local,port),2500)
                            Wire("ACCEPT "+ticket.substringAfter(' '),duo).use { work->bridge(game,work,true) }
                        }
                    }catch(e:CancellationException){throw e}
                     catch(_:Exception){ /* One visitor leaving must not close the other sessions. */ }
                }
            }
        }
    }

    // The two directions stop using packet lengths at different points in login.
    // Never parse or rewrite encrypted bytes (including encrypted packet lengths).
    private class Login {
        @Volatile private var challenge=false
        @Volatile private var plain=false
        fun lastFrame(packet:ByteString, fromServer:Boolean):Boolean {
            if (plain) return false
            val id=packet[0].toInt()
            if (fromServer) {
                if (id==2 || id==3) plain=true
                if (id==1) {
                    challenge=true
                    return true
                }
            } else if (id==1 && challenge) return true
            return false
        }
    }

    private suspend fun bridge(game:Socket,wire:Wire,hosting:Boolean)=coroutineScope {
        val login=Login()
        game.tcpNoDelay=true
        val input=game.source().buffer()
        val output=DataOutputStream(BufferedOutputStream(game.getOutputStream()))
        val forward=launch {
            try {
                while(isActive){
                    var size=0
                    for(i in 0..2){
                        val part=input.readByte().toInt() and 255
                        size=size or ((part and 127) shl (7*i))
                        if(part<128) break
                        require(i!=2)
                    }
                    require(size in 1..2097151)
                    val packet=input.readByteString(size.toLong())
                    val last=login.lastFrame(packet,hosting)
                    wire.send(packet)
                    if (last) break
                }
                val chunk=ByteArray(32768)
                while(isActive) {
                    val n=input.read(chunk)
                    if(n<0) break
                    if(n>0) wire.send(chunk.toByteString(0,n))
                }
            } catch(_:IOException) { /* local game closed */ }
            finally { wire.close() }
        }
        try {
            while(isActive){
                val packet=wire.next() as ByteString
                val last=login.lastFrame(packet,!hosting)
                var size=packet.size
                while(size>=128){output.writeByte((size and 127) or 128);size=size ushr 7}
                output.writeByte(size)
                packet.write(output)
                output.flush()
                if(last) break
            }
            while(isActive) {
                val chunk=wire.next() as ByteString
                require(chunk.size in 1..32768)
                chunk.write(output)
                output.flush()
            }
        } finally {
            game.close()
            forward.cancel()
        }
    }
}
