package com.tungsten.fcl.activity

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

private fun expiry(timestamp: Long) = SimpleDateFormat("M 月 d 日 HH:mm", Locale.CHINA)
    .apply { timeZone=TimeZone.getTimeZone("Asia/Shanghai") }.format(Date(timestamp))

@Composable
internal fun MemberPage(host: MainActivity, detail: Boolean) {
    val membership=remember { Membership(host) }
    val scope=rememberCoroutineScope()
    var state by remember { mutableStateOf<ChatPlan.State?>(null) }
    var account by remember { mutableStateOf<Membership.Extra?>(null) }
    var signedIn by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(version) {
        while (isActive) {
            try {
                val local=withContext(Dispatchers.IO) { membership.plan.status() }
                state=local
                signedIn=membership.signedIn()
                account=if (signedIn) withContext(Dispatchers.IO) { membership.extra() } else null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                account=null
                error="暂时查不到次数，请稍后重试。"
            }
            val now=System.currentTimeMillis()
            val next=(localMidnight(now) - now).coerceAtLeast(1000L)
            val until=if (state?.preview == true) state!!.trialEnd else account?.until ?: 0
            delay(minOf(next, if (until>now) until-now else next, if (signedIn) 60000L else next))
        }
    }
    val current=state
    val member=account?.takeIf { it.until>System.currentTimeMillis() }
    val usedTrial=current?.trialEnd != 0L
    val trial=current?.preview == true
    val left=(current?.remaining() ?: 0)+(member?.left ?: 0)
    val limit=if (member!=null || trial) ChatPlan.PREVIEW else ChatPlan.FREE
    val title=when {
        current==null -> "正在查看今日次数…"
        left==0 -> "今天的次数已用完"
        else -> "今天还能聊 $left 次"
    }
    val info=when {
        trial -> "体验会员 · 每天 $limit 次"
        member!=null -> "对话会员 · 每天 $limit 次"
        membership.demo && !usedTrial -> "每天免费 $limit 次 · 体验会员"
        else -> "每天免费 $limit 次 · 北京时间零点更新"
    }
    if (!detail) {
        ArrowPreference(title=title,summary=info,onClick={ host.verityPage=8 })
        return
    }

    Card(Modifier.fillMaxWidth()) {
        BasicComponent(title=title,summary="每天北京时间零点更新。只计算你发消息后收到的回复。")
        BasicComponent(title="免费对话",summary="每天 20 次，用完也能继续玩游戏。")
        BasicComponent(title=if (trial) "正在体验会员" else "对话会员",
            summary=when {
                trial -> "每天共 200 次，体验到 ${expiry(current!!.trialEnd)}，不会扣费。"
                member!=null -> "每天共 200 次，有效期至 ${expiry(member.until)}。"
                membership.demo && usedTrial -> "体验已结束，已恢复免费对话。"
                membership.demo -> "每天共 200 次。免费体验 24 小时，到期自动结束。"
                else -> "每天共 200 次，暂未开放购买。"
            })
    }
    if (membership.demo && current!=null && !usedTrial) {
        Button(onClick={
            busy=true
            scope.launch {
                try {
                    state=withContext(Dispatchers.IO) { membership.plan.startPreview() }
                    error=""
                    version++
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error="体验没有开启，请再试一次。" }
                finally { busy=false }
            }
        },modifier=Modifier.fillMaxWidth(),enabled=!busy,colors=ButtonDefaults.buttonColorsPrimary()) {
            NexioText("免费体验 24 小时")
        }
    }
    if (membership.online) {
        account?.let { NexioText("嵩序账号  ${it.account}") }
        Button(onClick={
            busy=true
            error=""
            scope.launch {
                try {
                    if (signedIn) {
                        if (!membership.logout()) error="本机已退出，请到嵩序账号检查已授权的设备。"
                    } else {
                        membership.login(host) { code ->
                            val answer=CompletableDeferred<Boolean>()
                            val cancel={ answer.complete(false); Unit }
                            host.launchNotice=LaunchNotice("登录嵩序账号","请核对授权码 $code，确认一致后再授权。",
                                listOf("去登录" to {answer.complete(true); Unit},"取消" to cancel),cancel)
                            try { answer.await() } finally {host.launchNotice=null}
                        }
                    }
                    version++
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {error="登录未完成，请再试一次。"}
                finally {busy=false}
            }
        },modifier=Modifier.fillMaxWidth(),enabled=!busy) {
            NexioText(if (busy) "请稍等…" else if (signedIn) "退出账号" else "登录嵩序账号，恢复会员")
        }
    }
    if (error.isNotEmpty()) {
        NexioText(error,color=NexioTheme.colorScheme.error)
        Button({error="";version++},Modifier.fillMaxWidth()) { NexioText("重试") }
    }
    NexioText("文字对话在手机上完成。",style=NexioTheme.textStyles.body2,color=NexioTheme.colorScheme.onSurfaceVariantSummary)
}

private fun localMidnight(now: Long): Long =
    ((now+28800000L)/ChatPlan.DAY+1)*ChatPlan.DAY-28800000L
