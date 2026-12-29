package com.tungsten.fcl.activity

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.songxu.download.ComponentFiles
import cn.songxu.download.ParallelFile
import cn.songxu.download.Transfer
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.overlaydialog.OverlayDialog
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.Collections
import java.util.zip.GZIPInputStream

// The invitation is kept only for this launch. Never store it in settings, logs or saved state.
internal class RoomPlan(val invitation:String?) {
    val summary get() = if (invitation==null) "本次当房主 · 点这里更改" else "本次加入朋友的房间 · 点这里更改"
}

@Composable
internal fun FriendsPage(host:MainActivity) {
    var invitation by remember { mutableStateOf(host.friends?.invitation.orEmpty()) }
    var confirm by remember { mutableStateOf<RoomPlan?>(null) }
    val colors=NexioTheme.colorScheme
    val text=NexioTheme.textStyles
    val width=Modifier.fillMaxWidth()
    NexioText("和朋友使用相同版本，取不同的游戏名字。选好后回首页点「开始联机」。",style=text.body2,color=colors.onBackground)
    Card(width) {
        BasicComponent(title="我来当房主",summary="进入自己的世界，点 Esc → 对局域网开放 → 开启。等邀请码弹出后，复制给朋友。")
    }
    Button({confirm=RoomPlan(null)},width,colors=ButtonDefaults.buttonColorsPrimary()){ NexioText("创建房间") }
    Card(width) {
        BasicComponent(title="加入朋友的房间",summary="填入邀请码。连上后，在游戏里点「多人游戏」，刷新并进入陶瓦联机大厅。")
    }
    TextField(value=invitation,onValueChange={invitation=it},label="朋友的邀请码",singleLine=true,maxLength=512,modifier=width)
    Button({confirm=RoomPlan(invitation.trim())},width,enabled=invitation.isNotBlank(),
        colors=ButtonDefaults.buttonColorsPrimary()){ NexioText("加入房间") }
    if (host.friends!=null) Button({host.friends=null;host.navigation.back()},width){ NexioText("改回单人游戏") }
    NexioText("联机中可从游戏侧栏的「功能 → 联机菜单」查看邀请码或断开。房主断开后房间会关闭。",style=text.footnote1,color=colors.onSurfaceVariantSummary)
    confirm?.let { plan ->
        OverlayDialog(show=true,title="使用陶瓦联机",onDismissRequest={confirm=null}) {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                NexioText("首次联机需下载约 4 MB。联机使用系统 VPN，可能断开其他 VPN。游戏退出或断开联机后会关闭连接。",style=text.body2,color=colors.onSurface)
                NexioText("联机服务和其他玩家可能看到网络地址、游戏名字和聊天内容。只和信任的朋友分享邀请码和世界。请遵守当地法律法规。",style=text.body2,color=colors.onSurface)
                Button({host.friends=plan;confirm=null;host.navigation.back()},width,colors=ButtonDefaults.buttonColorsPrimary()){NexioText("同意并继续")}
                Button({confirm=null},width){NexioText("取消")}
            }
        }
    }
}

internal object RoomFiles {
    private fun store(ctx:Context)=File(ctx.noBackupFilesDir,"terracotta-v1")
    fun binary(ctx:Context)=File(store(ctx),RoomParts.HASH+".so")
    fun verified(file:File)=file.isFile && !file.canWrite() && !Files.isSymbolicLink(file.toPath()) &&
        ParallelFile.valid(file,RoomParts.SIZE,RoomParts.HASH)

    fun prepare(ctx:Context,job:Transfer) {
        val dir=store(ctx)
        check(dir.mkdirs() || dir.isDirectory)
        val lib=binary(ctx)
        job.phase("检查联机组件","",0,true)
        if (!verified(lib)) {
            val chunks=ComponentFiles.fetch(dir,"下载陶瓦联机",RoomParts.blocks)
            job.phase("解压联机组件","",RoomParts.SIZE,true)
            val tmp=File.createTempFile("room-",".tmp",dir)
            try {
                FileOutputStream(tmp).use { output ->
                    check(tmp.setReadOnly())
                    val streams=Collections.enumeration(chunks.map { it.inputStream() })
                    SequenceInputStream(streams).use { all ->
                        GZIPInputStream(all).use { input ->
                            val buf=ByteArray(65536)
                            var size=0L
                            while(true) {
                                job.check()
                                val n=input.read(buf)
                                if(n<0) break
                                size+=n
                                check(size<=RoomParts.SIZE)
                                output.write(buf,0,n)
                                job.advance(n.toLong())
                            }
                        }
                    }
                    output.fd.sync()
                }
                check(verified(tmp))
                Files.move(tmp.toPath(),lib.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                chunks.forEach { it.delete() }
            } finally { tmp.delete() }
        }
    }
}
