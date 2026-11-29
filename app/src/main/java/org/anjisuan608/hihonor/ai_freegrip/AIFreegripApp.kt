package org.anjisuan608.hihonor.ai_freegrip

import android.app.Application
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.anjisuan608.hihonor.ai_freegrip.grip.GripState
import org.anjisuan608.hihonor.ai_freegrip.grip.GripSupportStatus
import org.anjisuan608.hihonor.ai_freegrip.grip.SmartGripRepository
import org.anjisuan608.hihonor.ai_freegrip.log.LogLevel
import org.anjisuan608.hihonor.ai_freegrip.log.LogRepository
import org.anjisuan608.hihonor.ai_freegrip.notification.LiveUpdateController
import org.anjisuan608.hihonor.ai_freegrip.notification.LiveUpdateService
import org.anjisuan608.hihonor.ai_freegrip.notification.LiveUpdateSnapshot
import org.anjisuan608.hihonor.ai_freegrip.notification.LiveUpdateSupport
import org.anjisuan608.hihonor.ai_freegrip.ui.GripUiState
import org.anjisuan608.hihonor.ai_freegrip.ui.theme.DarkMode

/**
 * 应用级共享容器——多 Activity 拆分后的**唯一状态源**。
 *
 * 四个界面（主页/模拟/设置/关于）各自是独立导出 Activity，但观察同一份
 * [uiState]（支持状态/握姿/注册位/模拟器选项）与主题设置；握持监听的
 * 注册/解注册由 [BaseAppActivity] 在每个前台 Activity 的 onResume/onPause
 * 桥接到这里（前台同时只有一个，系统切换顺序 pause→resume 保证监听不断档，
 * repository 对重复注册幂等）。
 *
 * 设置项持久化：深色模式三态与 OLED 纯黑开关存 SharedPreferences（仅本机偏好，
 * 不涉及任何个人信息，不触碰合规红线）。
 */
class AIFreegripApp : Application() {

    lateinit var gripRepository: SmartGripRepository
        private set

    lateinit var prefs: android.content.SharedPreferences
        private set

    /** 全应用共享的 UI 状态；所有 Activity 订阅同一实例（Compose state 自动重组）。 */
    var uiState by mutableStateOf(GripUiState())
        private set

    /** 深色模式三态，默认跟随系统。 */
    var darkMode by mutableStateOf(DarkMode.System)
        private set

    /** OLED 纯黑开关，默认关。 */
    var oledBlack by mutableStateOf(false)
        private set

    /** 实况通知开关，默认开启（设置页可关）。 */
    var liveUpdateEnabled by mutableStateOf(true)
        private set

    /**
     * 实况通知控制器（通知层的唯一出口）。
     *
     * 实况通知**只跟随真实握姿**：由 [SmartGripRepository] 的真实回调驱动，
     * 模拟器的 [setSimulatedGrip] 完全不参与，避免通知显示演示用的假状态。
     */
    private lateinit var liveUpdateController: LiveUpdateController

    /** 应用内日志仓库（日志页数据源；内存态，重启消失）。 */
    val logRepository: LogRepository by lazy { LogRepository.get(this) }

    override fun onCreate() {
        super.onCreate()
        gripRepository = SmartGripRepository(applicationContext)
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        liveUpdateController = LiveUpdateController(applicationContext) { currentSnapshot() }

        // 恢复设置项；脏数据由 DarkMode.fromName 回退「跟随系统」
        darkMode = DarkMode.fromName(prefs.getString(KEY_DARK_MODE, null))
        oledBlack = prefs.getBoolean(KEY_OLED_BLACK, false)
        liveUpdateEnabled = prefs.getBoolean(KEY_LIVE_UPDATE, true)

        // 官方要求：应用启动即查询设备支持状态（Application 创建早于任何界面）
        uiState = uiState.copy(support = gripRepository.querySupportState())
        publishLiveUpdate()
    }

    /** 当前实况通知快照（供通知控制器与前台服务读取当前状态）。 */
    private fun currentSnapshot(): LiveUpdateSnapshot =
        LiveUpdateSnapshot(grip = uiState.grip, support = uiState.support)

    /**
     * 构建当前状态的实况通知（供前台服务 `startForeground` 使用）。
     *
     * 返回 null 表示当前不应有常驻通知（设备不支持 / 开关关闭）。
     */
    fun currentLiveUpdateNotification(): Notification? {
        if (!liveUpdateEnabled || !LiveUpdateSupport.isSupported) return null
        return liveUpdateController.buildCurrentNotification()
    }

    /**
     * 确保握持监听器已注册（幂等）。
     *
     * 前台服务在进程被系统回收后重建时需要重新注册——此时没有任何 Activity 的
     * `onResume` 会触发，所以必须由服务自己保证监听存在。
     *
     * 同时**重新查询一次支持状态**：进程重启后 `uiState.support` 是重新查过的，
     * 但若上次查到的状态是「不支持/错误」而此刻设备条件已变化（如用户刚在系统设置里
     * 开启了 AI 随心握），这里重新查询能让服务自愈，不必等用户回到应用。
     */
    fun ensureLiveUpdateListenerRegistered() {
        val status = gripRepository.querySupportState()
        if (status != uiState.support) {
            uiState = uiState.copy(support = status)
        }
        if (!status.canRegister) {
            publishLiveUpdate()
            return
        }
        if (gripRepository.isRegistered) return
        registerIfPossible()
    }

    /**
     * 启动实况通知前台服务。
     *
     * 后台/锁屏期间系统会冻结传感器事件投递，前台服务是让握持状态持续更新的唯一途径
     * （官方 Sensors 文档：传感器事件应在前台或前台服务中获取）。
     *
     * ⚠️ Android 12+ 禁止从后台启动前台服务，故只能在**有界面可见时**调用。
     */
    fun startLiveUpdateService(context: Context) {
        if (!liveUpdateEnabled || !LiveUpdateSupport.isSupported) return
        runCatching { LiveUpdateService.start(context) }
            .onFailure { e -> Log.w(TAG, "cannot start live update service", e) }
    }

    /** 停止实况通知前台服务（用户关闭开关时调用）。 */
    fun stopLiveUpdateService(context: Context) {
        runCatching { LiveUpdateService.stop(context) }
            .onFailure { e -> Log.w(TAG, "cannot stop live update service", e) }
    }

    // ------------------------------------------------------------------
    // 握持监听生命周期（官方 2.4；由 BaseAppActivity 对每个前台界面调用）
    // ------------------------------------------------------------------

    /**
     * 当前处于前台（onResume）的界面数。
     *
     * 用于判定「何时可以解注册」：实况通知关闭时，没有前台界面就应当解注册
     * （官方建议，避免监听器泄漏）；实况通知开启时则需保持注册，见
     * [onPauseUnregister]。
     */
    private var foregroundActivityCount = 0

    /** 前台界面 onResume：设备支持时注册（内部幂等）。 */
    fun onResumeRegister() {
        foregroundActivityCount++
        // 用户重新进入应用 → 视为重新关注，恢复被划掉的通知的发布
        liveUpdateController.resumeAfterDismiss()
        if (uiState.support.canRegister) registerIfPossible()
    }

    /**
     * 前台界面 onPause。
     *
     * ⚠️ **实况通知开启时保持监听器注册**：实况通知要在应用退到后台时继续显示
     * 最新握姿（状态栏胶囊/通知卡片都要实时刷新）。若此处照官方建议无条件解注册，
     * 用户一回到桌面事件源就断了，通知会立刻冻结在旧状态。
     *
     * 实况通知关闭时仍按官方建议解注册，避免监听器泄漏。
     */
    fun onPauseUnregister() {
        foregroundActivityCount--
        if (liveUpdateEnabled) return
        releaseListener()
    }

    /** 解注册监听器并同步界面状态。 */
    private fun releaseListener() {
        gripRepository.unregister()
        uiState = uiState.copy(registered = false)
    }

    /**
     * 注册握持监听器。
     *
     * [SmartGripRepository.register] 本身幂等（已注册时只更新回调并返回 true），
     * 因此前台界面与 [LiveUpdateService] 可以共用同一个监听器实例，不会重复注册。
     *
     * - 实况通知**开启**：监听在后台保持存活（[onPauseUnregister] 不解注册），
     *   由前台服务保证进程不被回收、传感器事件持续投递；
     * - 实况通知**关闭**：严格按官方 2.4 在 onResume 注册、onPause 解注册。
     */
    private fun registerIfPossible() {
        val ok = gripRepository.register { grip ->
            // 回调已在 repository 内切到主线程
            uiState = uiState.copy(grip = grip)
            // INFO：传感器读取到的握持状态
            logRepository.info(TAG_GRIP, "握持状态回调：$grip")
            // 实况通知只跟随真实握姿（模拟器不参与）
            publishLiveUpdate()
        }
        uiState = uiState.copy(
            registered = ok,
            // 注册失败按官方映射为「其他错误」（状态 4），展示对应引导
            support = if (ok) uiState.support else GripSupportStatus.OtherError,
        )
        if (!ok) {
            // SDK 报错：按错误码分级（4 → FATAL，其余错误码 → ERROR）
            logRepository.log(
                LogLevel.fromSupportCode(GripSupportStatus.OtherError.sdkValue),
                TAG_GRIP,
                "握持监听注册失败（官方错误码 ${GripSupportStatus.OtherError.sdkValue}）",
            )
        } else {
            logRepository.info(TAG_GRIP, "握持监听注册成功")
        }
        publishLiveUpdate()
    }

    /** 「尝试重新检测」：重新查询支持状态，若恢复支持则立即补注册。 */
    fun recheckSupport() {
        val status = gripRepository.querySupportState()
        uiState = uiState.copy(support = status, registered = false)
        logSupportStatus(status, "重新检测支持状态")
        if (status.canRegister) registerIfPossible() else publishLiveUpdate()
    }

    /**
     * 记录一次支持状态查询结果。
     *
     * 按官方错误码分级（[LogLevel.fromSupportCode]）：能力缺失记 ERROR，
     * 其他错误记 FATAL，状态 0（支持）只记 INFO 免得刷屏。
     */
    private fun logSupportStatus(status: GripSupportStatus, reason: String) {
        val level = LogLevel.fromSupportStatus(status)
        if (level == LogLevel.INFO) {
            logRepository.info(TAG_GRIP, "$reason：支持（错误码 0）")
        } else {
            logRepository.log(level, TAG_GRIP, "$reason：${status.name}（错误码 ${status.sdkValue}）")
        }
    }

    /**
     * 刷新实况通知（通知卡片的「刷新状态」按钮）。
     *
     * 重新查询一次支持状态并同步到通知；不重新注册监听（避免与前台监听重复）。
     */
    fun refreshLiveUpdate() {
        val status = gripRepository.querySupportState()
        uiState = uiState.copy(support = status)
        publishLiveUpdate()
    }

    /**
     * 用户划掉了实况通知。
     *
     * 官方要求：用户划掉后不要重新发布（否则每次握姿变化都会把通知弹回来）。
     * 停止发布，等用户下次主动打开应用时再恢复。
     */
    fun onLiveUpdateDismissed() {
        liveUpdateController.onDismissedByUser()
    }

    /**
     * 系统当前是否允许本应用发布实况通知。
     *
     * 官方 API `canPostPromotedNotifications()`：用户在系统设置里关闭实况通知后
     * 返回 false——此时应引导用户去系统设置开启，而不是反复发通知。
     */
    fun canPostPromotedNotifications(): Boolean = liveUpdateController.canPostPromoted()

    /**
     * 打开系统的「实况通知」设置页。
     *
     * 官方文档给出的 intent action 是 `Settings.ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS`，
     * 但该常量在 API 37 的 SDK 中已更名为
     * `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`（since=36）。
     * 这里直接用新名（minSdk 36 起可用），避免引用已不存在的旧常量。
     */
    fun openPromotedNotificationSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { e ->
            Log.w(TAG, "cannot open promoted notification settings", e)
            // 个别 ROM 移除该入口时回退到应用通知设置页
            runCatching {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { e2 -> Log.w(TAG, "cannot open app notification settings", e2) }
        }
    }

    /**
     * 发布/更新实况通知。
     *
     * 开关关闭或未授予通知权限时直接跳过；内容由真实握姿 + 支持状态组成，
     * **不受模拟器影响**（模拟器只写 [uiState.simulatedGrip]）。
     */
    private fun publishLiveUpdate() {
        if (!liveUpdateEnabled) {
            liveUpdateController.cancel()
            return
        }
        // WARN：权限问题——实况通知开关已开，但系统未授予通知权限，
        // 通知会被系统静默丢弃（Android 13+ 的 notify() 不抛异常）。
        if (!liveUpdateController.hasNotificationPermission()) {
            logRepository.warn(
                TAG_LIVE,
                "实况通知已开启，但未授予 POST_NOTIFICATIONS 权限，通知将被系统丢弃",
            )
        }
        liveUpdateController.publish(
            LiveUpdateSnapshot(grip = uiState.grip, support = uiState.support)
        )
    }

    /** 模拟器选项（null = 跟随真实传感器）；仅模拟页写入，模拟页演示区消费。 */
    fun setSimulatedGrip(grip: GripState?) {
        uiState = uiState.copy(simulatedGrip = grip)
        // DEBUG：模拟器的操作（开发者关注的过程细节）
        logRepository.debug(
            TAG_SIM,
            if (grip == null) "清除模拟，回到跟随真实传感器" else "模拟握持状态：$grip",
        )
    }

    // ------------------------------------------------------------------
    // 设置项与页面无关的动作
    // ------------------------------------------------------------------

    /** 深色模式三态：写内存状态（即时换肤）+ 落盘（重启保留）。 */
    fun applyDarkMode(mode: DarkMode) {
        darkMode = mode
        prefs.edit { putString(KEY_DARK_MODE, mode.name) }
    }

    /** OLED 纯黑开关：写内存状态 + 落盘，默认关。 */
    fun applyOledBlack(enabled: Boolean) {
        oledBlack = enabled
        prefs.edit { putBoolean(KEY_OLED_BLACK, enabled) }
    }

    /**
     * 实况通知开关：写内存状态 + 落盘，默认开。
     *
     * 关闭时立即撤销已发布的实况通知并停止前台服务；若此时没有任何前台界面
     * （开关在后台被改，或进程刚启动即关闭），还要解注册监听器——否则监听器会一直挂着。
     */
    fun applyLiveUpdateEnabled(enabled: Boolean) {
        liveUpdateEnabled = enabled
        prefs.edit { putBoolean(KEY_LIVE_UPDATE, enabled) }
        // DEBUG：用户操作（开关切换）
        logRepository.debug(TAG_LIVE, if (enabled) "开启实况通知" else "关闭实况通知")
        if (enabled) {
            publishLiveUpdate()
        } else {
            liveUpdateController.cancel()
            stopLiveUpdateService(this)
            if (foregroundActivityCount <= 0) releaseListener()
        }
    }

    /**
     * 重启应用（状态 4「其他错误」的自救入口）：用启动器 Intent 以
     * `CLEAR_TASK + NEW_TASK` 重建任务栈——等效冷启动 UI，重新走一遍
     * 启动 → 支持状态查询 → 注册流程。用户主动点击，不属于「自启动」；
     * 不需要任何 manifest 权限。
     */
    fun restartApp(context: Context) {
        runCatching {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
                ?: error("launch intent unavailable")
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
            )
            context.startActivity(intent)
        }.onFailure { e -> Log.w(TAG, "cannot restart app", e) }
    }

    /**
     * 打开系统一级设置页。用户需自行进入开关/权限管理项
     * （官方引导文案已写明路径；深链到二级页依赖厂商私有 action，不通用）。
     * `ACTION_SETTINGS` 不需要任何权限，不违反「不新增权限」红线。
     */
    fun openSystemSettings(context: Context) {
        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_SETTINGS)) }
            .onFailure { e -> Log.w(TAG, "cannot open system settings", e) }
    }

    /**
     * 打开 Android 原生「应用语言」页（`ACTION_APP_LOCALE_SETTINGS`，API 33+，本项目 minSdk 36）。
     * 该 action 不需要任何权限；个别 ROM 移除入口时回退到本应用的详情页
     * （`ACTION_APPLICATION_DETAILS_SETTINGS`），用户仍可在系统页中管理语言/权限。
     */
    fun openAppLocaleSettings(context: Context) {
        val packageUri = Uri.fromParts("package", packageName, null)
        runCatching {
            context.startActivity(Intent(AndroidSettings.ACTION_APP_LOCALE_SETTINGS, packageUri))
        }.onFailure { e ->
            Log.w(TAG, "locale settings unavailable, fallback to app details", e)
            runCatching {
                context.startActivity(
                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                )
            }.onFailure { e2 -> Log.w(TAG, "cannot open app details settings", e2) }
        }
    }

    private companion object {
        const val TAG = "AIFreegrip"

        /** 日志标签：握持相关（传感器读取、SDK 错误码）。 */
        const val TAG_GRIP = "Grip"

        /** 日志标签：实况通知相关（权限、发布失败）。 */
        const val TAG_LIVE = "LiveUpdate"

        /** 日志标签：模拟器操作。 */
        const val TAG_SIM = "Simulator"

        /** 偏好文件名与 key：仅存本机 UI 偏好，不含任何个人信息。 */
        const val PREFS_NAME = "app_settings"
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_OLED_BLACK = "oled_black"
        const val KEY_LIVE_UPDATE = "live_update"
    }
}
