package com.tungsten.fcl.activity

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okhttp3.*
import okio.ByteString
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
    private class Wire(val hello:String, val duo:Boolean):WebSocketListener(),Closeable {
        private val events=Channel<Any>(256)
        private val queued=AtomicInteger()
        private val socket=http.newWebSocket(endpoint(duo),this)
        override fun onOpen(webSocket:WebSocket,response:Response) { webSocket.send(hello) }
        override fun onMessage(webSocket:WebSocket,text:String) {
            if(text.length>100 || events.trySend(text).isFailure) close()
        }
        override fun onMessage(webSocket:WebSocket,bytes:ByteString) {
            if(bytes.size !in 1..2097151 || queued.addAndGet(bytes.size)>8*1024*1024 || events.trySend(bytes).isFailure) close()
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(code,null);events.close() }
        override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) { events.close() }
        override fun close(){events.close();socket.cancel()}
        fun checkOpen(){
            events.tryReceive().let { if(it.isClosed) lost() else it.getOrNull()?.let { v-> interpret(v) } }
        }
        private fun lost():Nothing=throw RoomFailure("嵩序联机已断开，请检查网络或确认房主仍在世界中。")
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
        suspend fun next():Any=interpret(events.receiveCatching().getOrNull() ?: lost())
        suspend fun send(data:ByteString){
            while(socket.queueSize()>1024*1024) delay(12)
            if(!socket.send(data)) lost()
        }
    }

    private suspend fun notify(callback:(String,String,Boolean)->Unit,hint:String,code:String="",popup:Boolean=false) =
        withContext(Dispatchers.Main.immediate){callback(hint,code,popup)}

    suspend fun run(ctx:Context,plan:RoomPlan,name:String,callback:(String,String,Boolean)->Unit)=withContext(Dispatchers.IO){
        val idFile=File(ctx.noBackupFilesDir,"room-install-id")
        val id=idFile.takeIf{ it.isFile }?.readText()?.takeIf { it.matches(Regex("[a-f0-9]{32}")) }
            ?: UUID.randomUUID().toString().replace("-","").also { idFile.writeText(it) }
        val pin=plan.invitation?.takeLast(8)
        if(pin==null){
            notify(callback,"进入单人世界，点「菜单」→「对局域网开放」→「创建局域网世界」。开好后，在「邀请好友」或侧栏的联机菜单复制联机码。")
            val port=withTimeoutOrNull(30*60*1000L){
                var value:Int?=null
                while(value==null){delay(700);value=readPort(plan.portFile)}
                value
            } ?: throw RoomFailure("等候超时。开放世界后可在这里重新连接。")
            host(plan.portFile,port,"$name $id",plan.duo,callback)
        } else {
            try {
                Wire("JOIN $pin $name $id",plan.duo).use { wire->
                    check(wire.next()=="READY")
                    ServerSocket(0,1,local).use { entrance->
                        entrance.soTimeout=500
                        plan.portFile.writeText(entrance.localPort.toString())
                        notify(callback,"在「多人游戏」里点「嵩序房间」。没看到时，退出多人游戏再打开。",popup=true)
                        while(isActive){
                            wire.checkOpen()
                            val socket=try{entrance.accept()}catch(_:SocketTimeoutException){continue}
                            socket.use {
                                plan.portFile.delete()
                                bridge(socket,wire)
                            }
                            break
                        }
                    }
                }
                throw RoomFailure("已退出嵩序房间，需要时可以重新连接。")
            } finally { plan.portFile.delete() }
        }
    }

    private fun readPort(file:File)=runCatching { file.readText().toInt().takeIf{it in 1..65535} }.getOrNull()

    private suspend fun host(file:File,port:Int,identity:String,duo:Boolean,callback:(String,String,Boolean)->Unit)=coroutineScope {
        Wire("HOST $identity",duo).use { control->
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
                            Wire("ACCEPT "+ticket.substringAfter(' '),duo).use { work->bridge(game,work) }
                        }
                    }catch(e:CancellationException){throw e}
                     catch(_:Exception){ /* One visitor leaving must not close the other sessions. */ }
                }
            }
        }
    }

    private suspend fun bridge(game:Socket,wire:Wire)=coroutineScope {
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
                    wire.send(input.readByteString(size.toLong()))
                }
            } catch(_:IOException) { /* local game closed */ }
            finally { wire.close() }
        }
        try {
            while(isActive){
                val packet=wire.next() as ByteString
                var size=packet.size
                while(size>=128){output.writeByte((size and 127) or 128);size=size ushr 7}
                output.writeByte(size)
                packet.write(output)
                output.flush()
            }
        } finally {
            game.close()
            forward.cancel()
        }
    }
}
