package com.tungsten.fcl.activity

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import cn.songxu.download.Support
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.switchpreference.SwitchPreference
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.textfield.TextField
import com.haooz.nexioui.theme.NexioTheme
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import org.json.JSONObject

private val categories=linkedMapOf("game" to "游戏","network" to "联机","update" to "更新","voice" to "语音","idea" to "建议","other" to "其他")
@Composable private fun Hint(text:String)=NexioText(text,style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onSurfaceVariantSummary)
@Composable internal fun FeedbackPage(host:MainActivity) {
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("game") }
    var auto by remember { mutableStateOf(Support.enabled()) }
    var attach by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<Pair<Bitmap,ByteArray>?>(null) }
    var result by remember { mutableStateOf("") }
    var receipt by remember(note,kind,photo,attach) { mutableStateOf(Support.newReceipt()) }
    val info=remember { Support.details() }
    val code=remember { Support.lastCode() }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null && uri.scheme=="content") scope.launch {
            busy=true
            try {
                photo=withContext(Dispatchers.IO) {
                    val image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(host.contentResolver,uri)) { decoder,h,_ ->
                        val w=h.size.width;val height=h.size.height
                        require(w in 1..20000 && height in 1..20000)
                        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                        val scale=minOf(1.0,1280.0/maxOf(w,height))
                        decoder.setTargetSize(maxOf(1,(w*scale).toInt()),maxOf(1,(height*scale).toInt()))
                    }
                    val bytes=ByteArrayOutputStream()
                    for(q in listOf(83,65,45,28)){
                        bytes.reset();check(image.compress(Bitmap.CompressFormat.JPEG,q,bytes))
                        if(bytes.size()<=330000)break
                    }
                    require(bytes.size()<=330000)
                    image to bytes.toByteArray()
                }
                result=""
            } catch(e:Exception){result="图片无法读取或太大，请换一张。"} finally {busy=false}
        }
    }
    Hint("选择遇到的问题")
    categories.entries.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            row.forEach { (key,label)->
                if(key==kind) Button({},Modifier.weight(1f),colors=ButtonDefaults.buttonColorsPrimary()){NexioText(label)}
                else Button({kind=key},Modifier.weight(1f),enabled=!busy){NexioText(label)}
            }
        }
    }
    TextField(value=note,onValueChange={if(!busy)note=it.take(1000)},label="做了什么？随后发生了什么？",singleLine=false,maxLength=1000,modifier=Modifier.fillMaxWidth())
    photo?.let { Image(it.first.asImageBitmap(),"待发送截图",Modifier.fillMaxWidth().heightIn(max=220.dp)) }
    Button({if(photo!=null)photo=null else runCatching{picker.launch("image/*")}.onFailure{result="无法打开相册。"}},Modifier.fillMaxWidth(),enabled=!busy) {
        NexioText(if(photo==null)"添加截图（可选）" else "移除截图")
    }
    SwitchPreference(title="附上设备信息",summary="系统版本、设备型号和内存",checked=attach,onCheckedChange={if(!busy)attach=it})
    if(attach)Hint("${info.optString("model")} · Android API ${info.optString("sdk")} · ${info.optString("ramMB")} MB")
    Hint("提交内容包含分类、描述和版本号，保留 30 天。请遮挡截图中的个人信息，不要填写联机码或密码。")
    if(result.isNotEmpty()) NexioText(result,color=NexioTheme.colorScheme.onBackground)
    Button({
        busy=true
        val data=JSONObject().put("apk",info.getString("apk")).put("engine",info.getString("engine"))
        if(attach)for(k in listOf("sdk","model","ramMB"))data.put(k,info.getString(k))
        scope.launch {
            try {
                val sent=withContext(Dispatchers.IO){Support.send(receipt,kind,note.trim(),photo?.second,data)}
                result="已收到 · $sent\n可在「我的反馈」查看回复。"
                note="";photo=null;attach=false
            } catch(e:Exception){result="暂未确认提交，请检查网络后重试。"} finally {busy=false}
        }
    },Modifier.fillMaxWidth(),enabled=!busy&&note.isNotBlank(),colors=ButtonDefaults.buttonColorsPrimary()){
        NexioText(if(busy)"处理中…" else "提交反馈")
    }
    Card(Modifier.fillMaxWidth()){
        SwitchPreference(title="自动发送诊断",summary="可随时关闭，不影响提交反馈。",checked=auto,onCheckedChange={v->
            runCatching{Support.enable(v);auto=Support.enabled()}.onFailure{result="未能保存诊断设置。"}
        })
    }
    Hint("开启后向嵩序北京服务器发送设备型号、系统、内存、GPU、版本、时间、崩溃代码位置、更新与联机失败阶段、首帧耗时和帧率。服务器保留 30 天，断网最多缓存 7 天。关闭后清除待发记录。不自动发送截图、完整日志、录音、聊天或存档。")
    if(code.isNotBlank())Hint("最近诊断码  $code")
}

@Composable internal fun TicketList(){
    var rows by remember {mutableStateOf(emptyList<JSONObject>())}
    var message by remember {mutableStateOf("")}
    var attempt by remember {mutableIntStateOf(0)}
    var busy by remember {mutableStateOf(true)}
    LaunchedEffect(attempt){
        busy=true
        try {
            rows=withContext(Dispatchers.IO){Support.tickets(false)}
            rows=withContext(Dispatchers.IO){Support.tickets(true)}
            message=if(rows.isEmpty())"还没有反馈。遇到问题时，在「我的 → 问题反馈」告诉我们。" else "仅显示这台手机最近 30 天的反馈。"
        } catch(e:Exception){message="暂时无法刷新，已保留本机记录。"} finally {busy=false}
    }
    Hint(if(busy)"正在查询回复…" else message)
    rows.forEach { ticket->
        val state=when(ticket.optString("state")){"done"->"已处理";"review"->"处理中";"expired"->"已过期";else->"已收到"}
        Card(Modifier.fillMaxWidth()){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                NexioText((categories[ticket.optString("category")]?:"诊断")+" · "+state,color=NexioTheme.colorScheme.onBackground)
                Hint(ticket.optString("code"))
                ticket.optString("reply").takeIf{it.isNotBlank()}?.let{NexioText(it,color=NexioTheme.colorScheme.onBackground)}
            }
        }
    }
    Button({attempt++},Modifier.fillMaxWidth(),enabled=!busy){NexioText("刷新回复")}
}
