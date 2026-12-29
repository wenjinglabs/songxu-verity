package com.tungsten.fcl.activity

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.songxu.download.ComponentFiles
import cn.songxu.download.ParallelFile
import cn.songxu.download.Transfer
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.card.CardDefaults
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.BankCards
import com.haooz.nexioui.icon.extended.CloudFill
import com.haooz.nexioui.icon.extended.Link
import com.haooz.nexioui.blurbottomsheet.BlurBottomSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.Collections
import java.util.zip.GZIPInputStream

// The invitation is kept only for this launch. Never store it in settings, logs or saved state.
internal enum class RoomProvider(val label:String) { TERRA("陶瓦联机"), SONGXU("嵩序联机") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongxuPremium(monthPass: Boolean, openRooms: (() -> Unit)? = null, openSkins: (() -> Unit)? = null) {
    val offer=Premium.offer
    val styles = NexioTheme.textStyles
    val dark = monthPass || NexioTheme.isDark
    val paper = if (dark) Color(0xFF2C261E) else Color(0xFFFFF5E0)
    val gold = if (dark) Color(0xFFFFD584) else Color(0xFF855300)
    val ink = if (dark) Color(0xFFFFF6E7) else Color(0xFF422E12)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.defaultColors(paper, ink),
        insideMargin = PaddingValues(if (monthPass) 20.dp else 16.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(end = 8.dp).align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically) {
                Image(NexioIcons.BankCards, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(gold))
                Spacer(Modifier.width(8.dp))
                NexioText(if (monthPass) "Premium 月卡" else "Premium",
                    style = if (monthPass) styles.title3 else styles.title4,
                    color = gold, fontWeight = FontWeight.Bold)
            }
            Card(Modifier.align(Alignment.CenterVertically), cornerRadius = 20.dp,
                insideMargin = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                colors = CardDefaults.defaultColors(Color(0xFFFFE2A4), Color(0xFF653E00))) {
                NexioText(offer.badge, style = styles.footnote1, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(if (monthPass) 22.dp else 8.dp))
        if (monthPass) {
            NexioText("嵩序联机 · 主题与皮肤", style = styles.title4, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            NexioText("用联机码和朋友一起玩，换上喜欢的配色、封面和头像。", style = styles.body2, color = ink)
            NexioText(offer.note, style = styles.body2, color = ink)
            Spacer(Modifier.height(20.dp))
            if (openSkins!=null) Button(onClick=openSkins,modifier=Modifier.fillMaxWidth(),
                colors=ButtonDefaults.buttonColors(color=Color(0xFF51432F),contentColor=gold)) {
                NexioText("主题与皮肤",style=styles.body1,fontWeight=FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { openRooms?.invoke() }, enabled = openRooms != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(color = gold, contentColor = paper)) {
                NexioText(if (offer.available) "和朋友一起玩" else "查看联机选项", style = styles.body1, fontWeight = FontWeight.SemiBold)
            }
        } else {
            NexioText(if (offer==Offer.trial) "双方都选「嵩序联机」，无需开启 VPN。" else offer.note, style = styles.body2, color = ink)
        }
    }
}

internal class RoomPlan(val provider:RoomProvider, val invitation:String?, cache:File, val duo:Boolean=false) {
    val portFile = File(cache, "room-" + java.util.UUID.randomUUID())
    val summary get() = (if(duo) "嵩序双人备用" else provider.label) + if (invitation==null) " · 我是房主" else " · 加入朋友的房间"
    fun argument() = "-Dsongxu.room." + (if(invitation==null) "host" else "guest") + "=" + portFile.absolutePath
}

@Composable
internal fun FriendsPage(host:MainActivity) {
    val mine = host.navigation.current==PlayPage.MineFriends
    var provider by remember { mutableStateOf(if(mine) RoomProvider.SONGXU else host.friends?.provider ?: RoomProvider.TERRA) }
    val song = provider==RoomProvider.SONGXU
    var invitation by remember(provider) { mutableStateOf(host.friends?.takeIf{it.provider==provider}?.invitation.orEmpty()) }
    var duoHost by remember { mutableStateOf(host.friends?.let { it.duo && it.invitation == null } == true) }
    val pin=if(song) invitation.uppercase(java.util.Locale.ROOT).filterNot { it.isWhitespace() || it=='-' }.removePrefix("SX:") else invitation.trim()
    val valid=if(song) pin.matches(Regex("(?:2P)?[A-HJ-NP-Z2-9]{8}")) else pin.isNotBlank()
    var confirm by remember { mutableStateOf<RoomPlan?>(null) }
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    fun review(code:String?) {
        keyboard?.hide()
        focus.clearFocus(force=true)
        confirm=RoomPlan(provider,code,host.cacheDir, song && (if (code == null) duoHost else code.length==10))
    }
    val colors=NexioTheme.colorScheme
    val text=NexioTheme.textStyles
    val width=Modifier.fillMaxWidth()
    BoxWithConstraints(width, contentAlignment = Alignment.Center) {
        val labelWidth = with(LocalDensity.current) { 14.sp.toDp() * 4 }
        val slot = minOf((maxWidth - 10.dp) / 2, labelWidth + 62.dp)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoomProvider.entries.forEach { option ->
                val active = option == provider
                val tint = if (active) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()
                Button(onClick = {
                    focus.clearFocus(force = true)
                    provider = option
                }, modifier = Modifier.width(slot).semantics { selected = active },
                    colors = tint, cornerRadius = 24.dp, minHeight = 48.dp,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                    if (slot >= labelWidth + 44.dp) {
                        Image(if (option == RoomProvider.SONGXU) NexioIcons.CloudFill else NexioIcons.Link,
                            null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(tint.contentColor))
                        Spacer(Modifier.width(6.dp))
                    }
                    NexioText(option.label, style = text.body2, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (song) SongxuPremium(monthPass = false)
    else Card(width, colors = CardDefaults.defaultColors(colors.secondaryVariant),
        insideMargin = PaddingValues(16.dp)) {
        NexioText("双方都选「陶瓦联机」，使用相同版本和不同的游戏名。", style=text.body2,color=colors.onSecondaryVariant)
    }
    if (song && !Premium.offer.available) {
        host.updates.ManualCheck()
        Button({provider=RoomProvider.TERRA},width,colors=ButtonDefaults.buttonColorsPrimary()){ NexioText("改用陶瓦联机") }
        Button({host.friends=null;host.navigation.select(PlayPage.Home)},width){ NexioText("回到单人游戏") }
        return
    }
    val key=if(song) "联机码" else "邀请码"
    Card(width) {
        BasicComponent(title="我来当房主",summary="开始联机，进入单人世界，点「菜单」→「对局域网开放」→「开启」。把弹出的${key}发给朋友。")
    }
    if (song) SwitchPreference(title="双人备用线路", summary="普通线路连不上时再开。仅限房主和一位朋友。", checked=duoHost, onCheckedChange={duoHost=it})
    Button({review(null)},width,colors=ButtonDefaults.buttonColorsPrimary()){ NexioText("创建房间") }
    Card(width) {
        BasicComponent(title="加入朋友的房间",summary=if(song) "填码后开始联机，在「多人游戏」里进入「嵩序房间」。" else "填入邀请码。连上后，在「多人游戏」里刷新并进入陶瓦联机大厅。")
    }
    TextField(value=invitation,onValueChange={invitation=it},label=if(song) "朋友的联机码（含前缀）" else "朋友的邀请码",
        singleLine=true,maxLength=if(song) 32 else 512,modifier=width)
    if(song && invitation.isNotBlank() && !valid) NexioText("请填 8 位联机码。双人备用房请保留开头的 2P。",style=text.footnote1,color=colors.error)
    Button({review(pin)},width,enabled=valid,colors=ButtonDefaults.buttonColorsPrimary()){ NexioText("加入房间") }
    if (host.friends!=null) Button({host.friends=null;host.navigation.select(PlayPage.Home)},width){ NexioText("改回单人游戏") }
    NexioText("从游戏侧栏的「功能 → 联机菜单」查看${key}或断开。房主退出后房间会关闭。",style=text.footnote1,color=colors.onSurfaceVariantSummary)
    BlurBottomSheet(show=confirm!=null, title="使用"+provider.label, dimBackground=true,
        onDismissRequest={ confirm=null }) {
        // Nexio 0.1.7 draws a 76 dp header over content, and offsets the sheet by
        // the status bar plus 5 dp. Keep the actions above this and the gesture bar.
        val offset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 5.dp
        Column(width.navigationBarsPadding()
            .padding(start=22.dp,end=22.dp,top=76.dp,bottom=offset+16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Column(width.weight(1f, fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                NexioText(if(confirm?.duo==true) "双人备用房仅限 2 人，最长 6 小时。双方需更新至支持双人备用的版本。"
                    else if(song) "每间最多 5 人，最长 6 小时。请和朋友使用不同的游戏名。"
                    else "首次使用需下载约 4 MB。陶瓦需要系统 VPN 授权，可能断开你正在使用的其他 VPN。",
                    style=text.body2,color=colors.onSurface)
                NexioText(if(song) "嵩序通过${if(confirm?.duo==true) "腾讯云" else "阿里云"}转发游戏数据。为排障和防止滥用，游戏名、随机安装标识、IP、房间记录、连接时间、流量和峰值带宽会保留 30 天。不保存聊天内容或联机码。"
                    else "联机服务和其他玩家可能看到你的网络地址、游戏名和聊天内容。退出游戏或断开联机后，连接会关闭。",
                    style=text.body2,color=colors.onSurfaceVariantSummary)
                NexioText("只和信任的朋友分享${key}。取消后仍可玩单人游戏。",style=text.body2,
                    color=colors.onSurfaceVariantSummary,modifier=Modifier.padding(bottom=6.dp))
            }
            Button({
                confirm?.let { plan ->
                    confirm=null
                    if(host.navigation.current==PlayPage.Friends || host.navigation.current==PlayPage.MineFriends) {
                        host.friends=plan
                        host.navigation.select(PlayPage.Home)
                    }
                }
            },width,enabled=confirm!=null,colors=ButtonDefaults.buttonColorsPrimary()){NexioText("同意并继续")}
            Button({confirm=null},width){NexioText("取消")}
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
