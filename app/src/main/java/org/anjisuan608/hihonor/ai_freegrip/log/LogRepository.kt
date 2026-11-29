package org.anjisuan608.hihonor.ai_freegrip.log

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * 应用内日志仓库——**内存环形缓冲**，应用重启后消失（符合需求）。
 *
 * 设计要点：
 * - **容量可配**（500 / 2k / 5k / 10k），超量时淘汰最旧的记录；容量偏好落盘记忆。
 * - **筛选状态不落盘**：每次启动默认全部显示（需求明确不记忆用户筛选情况）。
 * - **增量更新**：用 Compose 的 `SnapshotStateList` 承载条目，Compose 只重组新增行，
 *   不做 O(n) 的全量拷贝——握持回调频繁，全量重建会白白拖慢界面。
 * - **跨线程安全**：日志可能来自 SDK 回调线程 / 广播接收器 / UI 线程，
 *   故所有状态变更统一 post 到主线程执行（主线程队列 FIFO，顺序不乱）。
 * - 与 `android.util.Log` **并行输出**：既进本应用的日志页，也进 logcat（方便真机排查）。
 */
class LogRepository private constructor(private val appContext: Context) {

    /** 主线程调度器：所有状态变更都在主线程执行（保证 Compose 状态安全）。 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 日志条目（Compose 可观察列表；与 [buffer] 同步，增量更新）。 */
    private val items = mutableStateListOf<LogEntry>()

    /** 真实数据（`ArrayDeque`：头部淘汰 O(1)，适合 10k 容量高频写入）。 */
    private val buffer = ArrayDeque<LogEntry>()

    /** 各级别的条数统计（增量维护，不受筛选影响，反映全部记录）。 */
    var counts: Map<LogLevel, Int> by mutableStateOf(LogLevel.entries.associateWith { 0 })
        private set

    /** 递增序号，作为界面行号。 */
    private var seq = 0

    /** 当前容量上限（可由设置修改并记忆）。 */
    var maxLines: Int by mutableIntStateOf(DEFAULT_MAX_LINES)
        private set

    /**
     * 各级别的显示开关。
     *
     * 默认全部显示（true = 显示）。**不落盘**——每次进程启动复位为全显。
     */
    var levelVisible: Map<LogLevel, Boolean> by mutableStateOf(LogLevel.entries.associateWith { true })
        private set

    init {
        // 恢复容量偏好（记忆用户选择）；损坏数据回退默认值
        maxLines = runCatching {
            val v = prefs.getInt(KEY_MAX_LINES, DEFAULT_MAX_LINES)
            if (v in ALLOWED_MAX_LINES) v else DEFAULT_MAX_LINES
        }.getOrDefault(DEFAULT_MAX_LINES)
    }

    private val prefs
        get() = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 记录一条日志。
     *
     * @param level 级别
     * @param tag 来源标签
     * @param message 正文
     */
    fun log(level: LogLevel, tag: String, message: String) {
        // 同时输出到 logcat，便于用 adb logcat 排查
        when (level) {
            LogLevel.FATAL -> Log.e(tag, message)
            LogLevel.ERROR -> Log.e(tag, message)
            LogLevel.WARN -> Log.w(tag, message)
            LogLevel.INFO -> Log.i(tag, message)
            LogLevel.DEBUG -> Log.d(tag, message)
        }
        // 状态变更统一回主线程（可能来自 SDK 回调线程）
        mainHandler.post { append(level, tag, message) }
    }

    fun debug(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)

    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)

    fun warn(tag: String, message: String) = log(LogLevel.WARN, tag, message)

    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)

    fun fatal(tag: String, message: String) = log(LogLevel.FATAL, tag, message)

    /** 追加一条记录（**主线程**）。 */
    private fun append(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(++seq, level, tag, message, System.currentTimeMillis())
        buffer.addLast(entry)
        // 超出容量 → 淘汰最旧的（ArrayDeque 的 removeFirst 是 O(1)）
        while (buffer.size > maxLines) {
            val removed = buffer.removeFirst()
            counts = counts.toMutableMap().apply {
                this[removed.level] = ((this[removed.level] ?: 0) - 1).coerceAtLeast(0)
            }
        }
        counts = counts.toMutableMap().apply { this[level] = (this[level] ?: 0) + 1 }
        // 同步到 Compose 可观察列表（仅新增/淘汰的行会触发重组）
        syncItems()
    }

    /**
     * 把缓冲区同步到 Compose 可观察列表。
     *
     * 两端都可能变化：**头部**淘汰旧条目、**尾部**追加新条目。
     * 故按条目身份（[LogEntry.seq]）对齐，而不是按位置——
     * 否则一旦错位（长度相同但内容不同）就会显示过期条目。
     *
     * 用 `removeAt(0)` 逐条移除：`SnapshotStateList` 的头部移除是 O(n)，
     * 但淘汰只在容量满时发生、每次最多淘汰 1 条，可接受。
     */
    private fun syncItems() {
        // 尾部：补齐新增的条目
        var i = items.size
        while (i < buffer.size) {
            items.add(buffer[i])
            i++
        }
        // 头部：移除已被淘汰的条目（按 seq 对齐，容忍错位）
        while (items.isNotEmpty() && items.first().seq != buffer.first().seq) {
            items.removeAt(0)
        }
        // 兜底：若长度仍不一致（异常情况），整体重建
        if (items.size != buffer.size) {
            items.clear()
            items.addAll(buffer)
        }
    }

    /**
     * 切换某级别的显示/隐藏。
     *
     * 点击已显示的级别 → 隐藏；点击已隐藏的 → 显示。**不落盘**，仅本次进程有效。
     */
    fun toggleLevel(level: LogLevel) {
        levelVisible = levelVisible.mapValues { (k, v) -> if (k == level) !v else v }
    }

    /** 修改容量上限并记忆。 */
    fun updateMaxLines(value: Int) {
        if (value !in ALLOWED_MAX_LINES) return
        maxLines = value
        // 立刻裁剪到新容量
        while (buffer.size > maxLines) {
            val removed = buffer.removeFirst()
            counts = counts.toMutableMap().apply {
                this[removed.level] = ((this[removed.level] ?: 0) - 1).coerceAtLeast(0)
            }
        }
        syncItems()
        prefs.edit { putInt(KEY_MAX_LINES, value) }
    }

    /** 清空当前日志。 */
    fun clear() {
        buffer.clear()
        items.clear()
        seq = 0
        counts = LogLevel.entries.associateWith { 0 }
    }

    /**
     * 导出全部记录为 `.log` 文本（**导出全部，不受筛选影响**——
     * 筛选只是显示层面的临时视图）。
     */
    fun exportText(): String = buffer.joinToString("\n") { it.toLogLine() }

    /**
     * 当前筛选后可见的记录。
     *
     * 读取 [items]（`SnapshotStateList`）即建立 Compose 的观察关系——
     * 条目增删时界面会自动刷新，故调用方**不要**把结果缓存起来。
     */
    fun visibleEntries(): List<LogEntry> =
        items.filter { levelVisible[it.level] != false }

    companion object {
        private const val TAG = "LogRepository"

        /** 偏好文件名（与设置项共用）。 */
        private const val PREFS_NAME = "app_settings"

        /** 容量偏好的 key。 */
        private const val KEY_MAX_LINES = "log_max_lines"

        /** 默认容量：500 行。 */
        const val DEFAULT_MAX_LINES = 500

        /** 可选容量档位。 */
        val ALLOWED_MAX_LINES = listOf(500, 2000, 5000, 10000)

        @Volatile
        private var instance: LogRepository? = null

        /** 获取单例（Application 持有，避免重复创建）。 */
        fun get(context: Context): LogRepository =
            instance ?: synchronized(this) {
                instance ?: LogRepository(context.applicationContext).also { instance = it }
            }
    }
}
