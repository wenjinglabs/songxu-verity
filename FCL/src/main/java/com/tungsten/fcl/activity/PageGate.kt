package com.tungsten.fcl.activity

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.haooz.nexioui.button.Button
import com.haooz.nexioui.button.ButtonDefaults
import com.haooz.nexioui.progressindicator.LinearProgressIndicator
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme

internal fun defaults(page: PlayPage): Array<Array<String>> {
    fun slot(id: String)=arrayOf("slot",id)
    return when (page) {
        PlayPage.Home -> arrayOf(slot("cover"),slot("main"))
        PlayPage.Mine -> arrayOf(slot("identity"),slot("pass"),slot("main"))
        PlayPage.Help -> arrayOf(
            arrayOf("info","第一次玩","点「开始游戏」，等手机转成横屏。选「单人游戏」，再点「创建新的世界」。"),
            arrayOf("info","继续玩","打开「单人游戏」，选上次的世界。"),
            arrayOf("info","移动和转身","轻推摇杆走路，向正前方推到底自动疾跑，收回一点恢复走路，松手停下。滑动空白处转身，点「潜行」切换蹲下和站起。"),
            arrayOf("info","怎么用手电筒？","选中手电筒，对着空处轻点「互动」开灯或关灯。点「换手」把灯放到副手，主手就能拿工具。"),
            arrayOf("info","怎么和黄豆互动？","拿着黄豆，对着空处点「互动」可以把它抛出去。「丢弃」要长按，避免误碰。"),
            arrayOf("info","怎么用嵩序联机？","双方都选「嵩序联机」。房主点「创建房间」并进入单人世界，把联机码发给朋友。朋友输入联机码，点「加入房间」。"),
            arrayOf("info","怎么用语音？","进入世界点「开麦」，准备好语音包后点「开启免提」，阅读说明并确认。以后进世界自动开麦，说完停一下，黄豆会用英语回答，画面上有中文字幕。点绿色的「关麦」取消自动开启。"),
            arrayOf("info","怎么和 Verity 聊天？","进入单人世界，点上方「聊天」，用「键盘」输入「你好」「天黑了怎么办」或「讲个故事」，点「确认」发送。"),
            slot("main"))
        else -> arrayOf(slot("main"))
    }
}

internal fun builtin(page: PlayPage)=PageResult.Ready(defaults(page).map { it.toList() })

// A destination pins one immutable layout for its whole visit, including outgoing animations.
@Composable
internal fun pageGate(host: MainActivity,page: PlayPage,visible: Boolean): PageResult.Ready? {
    if (page==PlayPage.Progress) return remember { builtin(page) }
    var last by remember(page) { mutableStateOf<PageResult.Ready?>(null) }
    if (!visible) return last
    var attempt by remember(page) { mutableIntStateOf(0) }
    var approval by remember(page) { mutableStateOf<PagePart?>(null) }
    var result by remember(page,attempt) { mutableStateOf<PageResult?>(null) }
    LaunchedEffect(page,attempt) {
        val resolved=PageChannel.enter(host.applicationContext,page,approval,attempt>0)
        if (resolved is PageResult.Ready) last=resolved
        result=resolved
    }
    when (val value=result) {
        is PageResult.Ready -> return value
        null -> LinearProgressIndicator(Modifier.fillMaxWidth(),null)
        else -> {
            val offer=(value as? PageResult.Confirm)?.part
            NexioText(if (offer==null) "页面更新未完成，请检查网络后重试。"
                else "「${page.title}」有新版。使用当前网络下载约 ${(offer.size+999)/1000} KB？",
                style=NexioTheme.textStyles.body1,color=NexioTheme.colorScheme.onBackground)
            Button({ approval=offer; attempt++ },Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColorsPrimary()){
                NexioText(if (offer==null) "重试" else "下载并打开")
            }
            if (offer!=null) Button({ approval=null; attempt++ },Modifier.fillMaxWidth()) {
                NexioText("已连接 Wi-Fi，重新检查")
            }
        }
    }
    return null
}
