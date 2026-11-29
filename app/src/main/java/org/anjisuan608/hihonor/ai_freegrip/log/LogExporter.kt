package org.anjisuan608.hihonor.ai_freegrip.log

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import java.io.FileNotFoundException

/**
 * 日志导出与复制。
 *
 * **导出**：走系统文件选择器（SAF，`ACTION_CREATE_DOCUMENT`）让用户自选保存位置——
 * 不需要任何存储权限，也不必申请 `MANAGE_EXTERNAL_STORAGE`（AGENTS.md 红线 4）。
 * 导出内容为 `.log` 纯文本，格式见 [LogEntry.toLogLine]。
 *
 * **复制**：写入系统剪贴板，用户可粘贴到任意位置。
 */
object LogExporter {

    private const val TAG = "LogExporter"

    /** 导出文件的 MIME 类型（纯文本）。 */
    const val MIME_TYPE = "text/plain"

    /** 导出文件的建议扩展名。 */
    const val FILE_EXTENSION = ".log"

    /**
     * 启动导出流程。
     *
     * @param launcher 由 Activity 注册的 `CreateDocument` launcher
     * @param suggestedName 建议文件名（调用方应已带好 `.log` 后缀）
     */
    fun launchExport(
        launcher: ActivityResultLauncher<String>,
        suggestedName: String,
    ) {
        launcher.launch(suggestedName)
    }

    /**
     * 把日志文本写入用户选择的 Uri。
     *
     * @return 是否写入成功
     */
    fun writeTo(context: Context, uri: Uri, content: String): Boolean = try {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        true
    } catch (e: FileNotFoundException) {
        Log.w(TAG, "cannot write log file: $uri", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "no permission to write log file: $uri", e)
        false
    } catch (e: Exception) {
        Log.w(TAG, "write log file failed: $uri", e)
        false
    }

    /**
     * 复制文本到系统剪贴板。
     *
     * @return 是否复制成功
     */
    fun copyToClipboard(context: Context, label: String, content: String): Boolean = try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, content))
        true
    } catch (e: Exception) {
        Log.w(TAG, "copy to clipboard failed", e)
        false
    }
}
