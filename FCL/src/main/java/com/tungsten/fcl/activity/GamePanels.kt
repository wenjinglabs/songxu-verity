package com.tungsten.fcl.activity

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme

private val ink @Composable get() = NexioTheme.colorScheme.onSurface
private val muted @Composable get() = NexioTheme.colorScheme.onSurfaceVariantSummary
private val accent @Composable get() = NexioTheme.colorScheme.primary

@Composable
private fun Action(label:String, click:()->Unit, modifier:Modifier=Modifier,
                   primary:Boolean=false, enabled:Boolean=true, danger:Boolean=false) {
    val colors=when {
        primary -> ButtonDefaults.buttonColorsPrimary()
        danger -> ButtonDefaults.buttonColors(contentColor=NexioTheme.colorScheme.error)
        else -> ButtonDefaults.buttonColors()
    }
    Button(click,modifier,enabled=enabled,minWidth=0.dp,colors=colors) {
        NexioText(label,style=NexioTheme.textStyles.body2)
    }
}

// Use a separate focusable window. The game consumes touch and Back in its own window.
@Composable
private fun GamePanel(title:String,voice:Boolean,close:()->Unit,body:@Composable ColumnScope.()->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val view = LocalView.current
        LaunchedEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowInsetsControllerCompat(window, view).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        Card(Modifier.safeDrawingPadding().padding(12.dp).widthIn(max=408.dp).fillMaxWidth(),
            insideMargin=PaddingValues(start=18.dp,end=18.dp,top=10.dp,bottom=18.dp)) {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(voice) Image(painterResource(com.tungsten.fcl.R.drawable.huangdou_face),null,
                        Modifier.size(32.dp).clip(CircleShape))
                    else Image(NexioIcons.Link,null,Modifier.size(25.dp),colorFilter=ColorFilter.tint(accent))
                    NexioText(title,modifier=Modifier.weight(1f),style=NexioTheme.textStyles.title3,
                        color=ink)
                    FlatIconButton(onClick=close,modifier=Modifier.size(48.dp)) {
                        Image(NexioIcons.Close,"关闭面板",Modifier.size(22.dp),colorFilter=ColorFilter.tint(muted))
                    }
                }
                Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp),content=body)
            }
        }
    }
}

@Composable
internal fun RoomPanel(title:String,message:String,code:String,codeName:String,live:Boolean,owner:Boolean,
                       copied:Boolean,close:()->Unit,copy:()->Unit,disconnect:()->Unit,retry:()->Unit) {
    GamePanel(title,false,close) {
        if(code.isNotBlank()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    NexioText(codeName,color=muted,style=NexioTheme.textStyles.footnote1)
                    NexioText(code,color=accent,style=NexioTheme.textStyles.title3)
                }
                Action(if(copied) "已复制" else "复制",copy)
            }
        }
        NexioText(message,color=muted,style=NexioTheme.textStyles.body2)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(live) Action(if(owner) "关闭房间" else "退出房间",disconnect,Modifier.weight(1f),danger=true)
            else Action("重新连接",retry,Modifier.weight(1f))
            Action("回到游戏",close,Modifier.weight(1f),primary=true)
        }
    }
}

@Composable
internal fun VoicePanel(ready:Boolean, listening:Boolean, decoding:Boolean, thinking:Boolean, answer:String?, hint:String,
                        draft:String, edit:(String)->Unit, close:()->Unit, send:()->Unit,
                        dictate:()->Unit, enable:()->Unit, replay:()->Unit, prepare:@Composable ()->Unit) {
    var consent by remember { mutableStateOf(false) }
    GamePanel(if(consent) "开启免提" else "和 Verity 聊天",true,close) {
        val focus=LocalFocusManager.current
        val styles=NexioTheme.textStyles
        if(consent) {
            NexioText("同意后，每次进入世界会自动开麦。说完停一下，黄豆就会回答。点「关麦」可取消自动开启。",
                style=styles.body2,color=ink)
            NexioText("可能听到周围人的声音。录音仅在本机识别，不保存、不发到公屏。开启云端 AI 后会发送转写文字。",style=styles.body2,color=muted)
            if(hint.isNotBlank()) NexioText(hint,style=styles.footnote1,color=accent)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Action("返回",{consent=false},Modifier.weight(1f))
                Action("同意并开启免提",enable,Modifier.weight(2f),primary=true)
            }
        } else {
            if(answer!=null) NexioText(answer,style=styles.body2,color=ink)
            if(hint.isNotBlank()) NexioText(hint,style=styles.footnote1,color=accent)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextField(value=draft,onValueChange=edit,label="想对黄豆说什么？",singleLine=true,maxLength=160,
                    useLabelAsPlaceholder=true,readOnly=listening || thinking,modifier=Modifier.weight(1f))
                Action("发送",{focus.clearFocus();send()},Modifier.width(72.dp),primary=true,enabled=!thinking && !listening && draft.isNotBlank())
            }
            if(!ready) prepare() else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Action(if(decoding) "听写中" else if(listening) "说完了" else "说话",
                        {focus.clearFocus();dictate()},Modifier.weight(1f),enabled=!thinking && !decoding)
                    if(answer!=null) Action("重听",replay,Modifier.weight(1f),enabled=!thinking && !listening)
                    Action("开启免提",{focus.clearFocus();consent=true},Modifier.weight(1f),primary=true,enabled=!thinking && !listening)
                }
            }
        }
    }
}
