package com.tungsten.fcl.activity

import android.app.*
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor

/** The tunnel is bound to an explicit in-game request, never restored by Android. */
class RoomVpnService:VpnService() {
    private var tunnel:ParcelFileDescriptor?=null
    private var session=-1

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val id=intent?.getIntExtra("room",-1) ?: -1
        if (intent?.action=="disconnect") {
            if (id==session) close()
            if(tunnel==null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val request=RoomSession.take(id)
        if (request==null) {
            if(tunnel==null) stopSelf(startId)
            return START_NOT_STICKY
        }
        session=id
        try {
            val channel="terracotta-room"
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel,"好友联机",NotificationManager.IMPORTANCE_LOW))
            val disconnect=PendingIntent.getService(this,id,
                Intent(this,RoomVpnService::class.java).setAction("disconnect").putExtra("room",id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notice=Notification.Builder(this,channel)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("嵩序黄豆 · 好友联机")
                .setContentText("陶瓦联机正在运行").setOngoing(true)
                .addAction(Notification.Action.Builder(null,"断开联机",disconnect).build()).build()
            startForeground(2415,notice)
            tunnel?.close()
            // Match FCL's EasyTier setup: do not feed the tunnel transport back into itself.
            val builder=Builder().setSession("嵩序黄豆 · 陶瓦联机").addDisallowedApplication(packageName)
            tunnel=request.startVpnService(builder)
        } catch(e:Exception) {
            request.reject()
            close()
        }
        return START_NOT_STICKY
    }

    private fun close() {
        val old=session
        session=-1
        runCatching { tunnel?.close() }
        tunnel=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        if(old>=0) RoomSession.lost(old)
        stopSelf()
    }
    override fun onRevoke() { Handler(Looper.getMainLooper()).post { close() } }
    override fun onDestroy() {
        val old=session
        session=-1
        runCatching { tunnel?.close() }
        tunnel=null
        if(old>=0) RoomSession.lost(old)
        super.onDestroy()
    }
}
