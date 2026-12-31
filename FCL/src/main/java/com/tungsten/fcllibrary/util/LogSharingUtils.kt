package com.tungsten.fcllibrary.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.mio.util.showErrorDialog
import com.tungsten.fclcore.util.Pair.pair
import com.tungsten.fclcore.util.io.HttpRequest
import com.tungsten.fcl.R
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.ui.ProgressDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

fun uploadLog(activity: AppCompatActivity, log: String) {
    val support=cn.songxu.download.Support
    // Match only ordinary Java stack locations. Never upload raw log lines.
    val frame=Regex("""^\s*at ([a-zA-Z0-9_.$]+)\([a-zA-Z0-9_.$]+:(\d{1,8})\)\s*$""")
    val stack=log.lineSequence().mapNotNull { frame.matchEntire(it)?.groupValues }
        .take(16).joinToString(";"){it[1]+":"+it[2]}.take(2200)
    val data=support.details().put("frames",stack)
    val key=support.newReceipt()
    val source=activity.javaClass.simpleName.filter{it.isLetterOrDigit()}.take(48)
    android.app.AlertDialog.Builder(activity).setTitle("发送诊断摘要？")
        .setMessage("仅发送以下摘要至嵩序北京服务器，保留 30 天。不会发送完整日志。\n\n"+data.toString(2))
        .setNegativeButton("取消",null).setPositiveButton("发送"){_,_->
            activity.lifecycleScope.launch {
                val result=runCatching { withContext(Dispatchers.IO){support.send(key,"manual","手动诊断 "+source,null,data)} }
                if(!activity.isFinishing && !activity.isDestroyed) android.app.AlertDialog.Builder(activity)
                    .setMessage(result.fold({"诊断码  $it\n可在「我的反馈」查看回复。"},{"未能提交，请稍后再试。"}))
                    .setPositiveButton("知道了",null).show()
            }
        }.show()
}

/**
 * 分享日志文件。默认从日志内容中自动查找 JVM 崩溃报告 hs_err 一并附带，
 * 并对 --accessToken 后的 token 做脱敏（与 latest_game.log 的 *** 一致）；
 * 超过 8 MB 的文件跳过处理直接分享原文件。文件处理在 IO 线程执行，避免大日志阻塞主线程。
 */
fun shareLogFile(activity: AppCompatActivity, file: File) {
    activity.lifecycleScope.launch {
        if (!withContext(Dispatchers.IO) { file.exists() }) return@launch
        val merged = try {
            withContext(Dispatchers.IO) {
                if (file.length() <= MAX_SHARE_LOG_SIZE) createSharedLogFile(file) else null
            }
        } catch (e: Exception) {
            Toast.makeText(activity, e.message, Toast.LENGTH_SHORT).show()
            return@launch
        }
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.provider", merged ?: file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(
                Intent.createChooser(
                    intent,
                    activity.getString(R.string.crash_reporter_share)
                )
            )
        } catch (e: Exception) {
            Toast.makeText(activity, e.message, Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * 生成脱敏后的临时日志文件（含 hs_err 附加段）。
 */
private fun createSharedLogFile(file: File): File {
    val merged = Files.createTempFile("fcl-latest-", ".log").toFile()
    try {
        merged.bufferedWriter(Charsets.UTF_8).use { writer ->
            var hsErrFile: File? = null
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    if (hsErrFile == null) {
                        findFatalErrorLogPath(line)?.let { hsErrFile = File(it) }
                    }
                    writer.write(maskAccessToken(line))
                    writer.newLine()
                }
            }
            hsErrFile?.takeIf { it.exists() }?.let { hsErr ->
                writer.newLine()
                hsErr.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        writer.write(maskAccessToken(line))
                        writer.newLine()
                    }
                }
            }
        }
        return merged
    } catch (e: Exception) {
        merged.delete()
        throw e
    }
}

/**
 * 从日志内容中解析 JVM 崩溃时打印的 hs_err 报告路径。
 */
fun findFatalErrorLogPath(log: String): String? {
    val pattern = Regex("^\\s*#?\\s*(.*hs_err_pid\\d+\\.log.*)\\s*$", RegexOption.MULTILINE)
    return pattern.find(log)?.groupValues?.get(1)?.trim()
}

/** 可分享日志的大小上限（8 MB，与崩溃页上传路径一致）。 */
private const val MAX_SHARE_LOG_SIZE = 8L * 1024 * 1024

private val ACCESS_TOKEN_REGEX = Regex("--accessToken(?:\\s+|\\s*=\\s*)\\S+")

private fun maskAccessToken(line: String): String =
    line.replace(ACCESS_TOKEN_REGEX, "--accessToken ***")
