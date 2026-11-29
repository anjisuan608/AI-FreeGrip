package org.anjisuan608.hihonor.ai_freegrip.log

/**
 * 一条日志记录。
 *
 * @param seq 递增序号（同时用作界面左侧的行号）
 * @param level 日志级别
 * @param tag 来源标签（如 `Grip`、`Simulator`、`LiveUpdate`）
 * @param message 正文
 * @param timestamp 记录时刻（毫秒时间戳）
 */
data class LogEntry(
    val seq: Int,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val timestamp: Long,
) {
    /**
     * 导出为 `.log` 文件的一行。
     *
     * 格式参考 logcat：`时间 级别/标签 (pid) 正文`，便于用文本工具/`adb logcat` 风格查看。
     */
    fun toLogLine(): String {
        val time = java.text.SimpleDateFormat(
            "MM-dd HH:mm:ss.SSS",
            java.util.Locale.US,
        ).format(java.util.Date(timestamp))
        return "$time ${level.name}/$tag (${android.os.Process.myPid()}) $message"
    }
}
