package com.tungsten.fcl.activity

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import cn.songxu.download.*
import com.haooz.nexioui.arrowpreference.ArrowPreference
import com.haooz.nexioui.basiccomponent.BasicComponent
import com.haooz.nexioui.button.*
import com.haooz.nexioui.card.Card
import com.haooz.nexioui.card.CardDefaults
import com.haooz.nexioui.icon.NexioIcons
import com.haooz.nexioui.icon.extended.*
import com.haooz.nexioui.text.NexioText
import com.haooz.nexioui.theme.NexioTheme
import kotlinx.coroutines.*
import org.json.JSONObject

// A public trial announcement, never proof of purchase. Unknown or missing fields
// (including an offline launch) must not revoke or reopen an existing offer.
internal enum class Offer(val badge:String, val note:String, val available:Boolean) {
    trial("限时免费","无需开通，不会自动扣费。",true),
    notice("即将结束","限免即将结束，不会自动扣费。请及时更新，单人游戏和陶瓦仍可用。",true),
    update("请更新","请到「设置 → 软件更新」更新后查看月卡。仍可单人玩或使用陶瓦联机。",false),
    ended("限免结束","限免已结束，请更新后查看月卡。仍可单人玩或使用陶瓦联机。",false)
}
internal object Premium {
    var offer by mutableStateOf(Offer.trial)
        private set
    private fun prefs(ctx:Context) = ctx.getSharedPreferences("launcher-offer", Context.MODE_PRIVATE)
    fun restore(ctx:Context) {
        val value = prefs(ctx).getString("status",null)
        offer = Offer.entries.find { it.name==value } ?: Offer.trial
    }
    fun read(ctx:Context, json:JSONObject) {
        val status = json.optString("premium")
        val next = Offer.entries.find { it.name==status } ?: return
        if (next!=offer) {
            prefs(ctx).edit().putString("status",status).apply()
            offer=next
        }
    }
}

@Composable
internal fun ProfileAvatar(choice:Appearance) {
    val colors=NexioTheme.colorScheme
    val photo=rememberSkinImage(choice.avatarFile)
    Card(Modifier.size(68.dp),cornerRadius=34.dp,
        colors=CardDefaults.defaultColors(colors.primary,colors.onPrimary)) {
        if (photo!=null) Image(photo,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else if (choice.avatar==Avatar.Bean)
            Image(painterResource(com.tungsten.fcl.R.drawable.huangdou_face),null,Modifier.fillMaxSize())
        else Image(when (choice.avatar) {
            Avatar.Cloud -> NexioIcons.CloudFill
            Avatar.Link -> NexioIcons.Link
            else -> NexioIcons.ContactsCircle
        },null,Modifier.fillMaxSize().padding(14.dp),colorFilter=ColorFilter.tint(colors.onPrimary))
    }
}

private enum class Outfit(val label:String,val accent:Int,val art:Cover,val icon:Avatar) {
    Gold("蜜糖金",0xFFAD7000.toInt(),Cover.Second,Avatar.Bean),
    Lake("冰湖青",0xFF007C91.toInt(),Cover.First,Avatar.Cloud),
    Rose("晚霞玫瑰",0xFFC53268.toInt(),Cover.Second,Avatar.Link)
}

// The existing gold skin is the membership accent; use the same scheme in both modes.
@Composable
internal fun membershipScheme() = Appearance(style=Style.Custom, custom=Outfit.Gold.accent).scheme(NexioTheme.isDark)

@Composable
internal fun SkinOptions() {
    val ctx=LocalContext.current
    val prefs=LocalAppearance.current
    val choice=prefs.choice
    val offer=Premium.offer
    val colors=NexioTheme.colorScheme
    val text=NexioTheme.textStyles
    val scope=rememberCoroutineScope()
    var portrait by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri!=null && Premium.offer.available) scope.launch {
            error=""
            loading=true
            val face=portrait
            try {
                val file=withContext(Dispatchers.IO) { SkinImages.importPhoto(ctx,uri,face) }
                if (Premium.offer.available) prefs.choose(if (face) prefs.choice.copy(avatarFile=file)
                    else prefs.choice.copy(bannerFile=file, useAlbum=true))
                else java.io.File(ctx.noBackupFilesDir,file).delete()
            } catch(e:CancellationException) {throw e}
            catch(_:Exception) {error="图片没能打开，请换一张试试。"}
            finally {loading=false}
        }
    }
    fun pick(face:Boolean) {
        if (loading || !Premium.offer.available) return
        portrait=face
        try { picker.launch("image/*") }
        catch (_:android.content.ActivityNotFoundException) {error="手机上没有可用的图片选择器。"}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        ProfileAvatar(choice)
        Column(Modifier.weight(1f)) {
            NexioText("Premium 皮肤",style=text.title4,color=membershipScheme().primary)
            NexioText(if(offer==Offer.trial) "月卡限时免费 · 只改变启动器外观" else offer.note,
                style=text.footnote1,color=colors.onSurfaceVariantSummary)
        }
    }
    if (offer.available) {
        Card(Modifier.fillMaxWidth()) {
            Outfit.entries.forEach { outfit ->
                val selection=choice.copy(style=Style.Custom,custom=outfit.accent,cover=outfit.art,avatar=outfit.icon,
                    bannerFile="",avatarFile="")
                BasicComponent(title=outfit.label,summary=outfit.art.label,
                    startAction={Image(NexioIcons.Theme,null,Modifier.size(26.dp),
                        colorFilter=ColorFilter.tint(selection.scheme(NexioTheme.isDark).primary))},
                    onClick={if(!loading && Premium.offer.available) prefs.choose(selection)},
                    endActions={if (selection==choice) Image(NexioIcons.Ok,"已选择",Modifier.size(24.dp),
                        colorFilter=ColorFilter.tint(colors.primary))})
            }
            ArrowPreference(title="从相册选封面",summary="首页和下载页共用",onClick={pick(false)})
            ArrowPreference(title="从相册选头像",summary="显示在「我的」",onClick={pick(true)})
        }
        if (loading) NexioText("正在处理图片…",color=colors.onBackground)
        if (error.isNotEmpty()) NexioText(error,color=colors.error)
        NexioText("图片只保存在这台手机上，不会上传。选择套装会替换当前的配色、封面和头像。",
            style=text.footnote1,color=colors.onSurfaceVariantSummary)
    }
    if (choice.bannerFile.isNotEmpty() || choice.avatarFile.isNotEmpty() || choice.avatar!=Avatar.Bean) {
        Card(Modifier.fillMaxWidth()) {
            if (choice.bannerFile.isNotEmpty()) BasicComponent(title="恢复默认封面",onClick={
                prefs.choose(prefs.choice.copy(cover=Cover.Auto,bannerFile="")) })
            if (choice.avatarFile.isNotEmpty() || choice.avatar!=Avatar.Bean) BasicComponent(title="恢复黄豆头像",onClick={
                prefs.choose(prefs.choice.copy(avatar=Avatar.Bean,avatarFile="")) })
        }
    }
}
