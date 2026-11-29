package org.anjisuan608.hihonor.ai_freegrip.notification

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import org.anjisuan608.hihonor.ai_freegrip.AIFreegripApp

/**
 * 实况通知的前台服务——**让握持监听在后台/锁屏期间继续存活**。
 *
 * ## 为什么必须有它
 *
 * 官方 Sensors 文档明确写着："it's best to detect sensor events either when your app is
 * in the foreground or as part of a foreground service"——**后台应用拿不到传感器事件**。
 * AI 随心握的握持事件正来自机身运动传感器（`HWExtMotion`），因此：
 *
 * - 仅靠 Activity 的 `onResume` 注册监听：一旦退到桌面/锁屏，系统会冻结甚至回收进程，
 *   事件不再投递 → 实况通知的胶囊/卡片停在旧状态（用户实测到的现象）；
 * - 进程被回收后，即使解锁回应用，**重新注册也要等进程存活才行**，所以表现为
 *   「解锁后仍有概率不响应」。
 *
 * 前台服务把进程提升为「前台优先级」：既不被轻易回收，也让系统按前台规则投递传感器事件。
 * 这也是官方 Live Update 的通行做法（导航/配送类实况通知均由前台服务驱动）。
 *
 * ## 与通知的关系
 *
 * 前台服务必须挂一条常驻通知。这里**直接复用实况通知本身**（同一个
 * [LiveUpdateController.NOTIFICATION_ID]），不额外产生第二条通知：
 * `startForeground` 用当前实况通知占位，之后由 [LiveUpdateController] 持续更新同一条。
 *
 * ## 生命周期
 *
 * - 启动时机：实况通知开关开启且设备支持时（[AIFreegripApp] 负责调度）；
 * - 停止时机：用户关闭实况通知开关、或设备不支持该能力时；
 * - 进程被回收后系统会以 `START_STICKY` 重建本服务 → 自动重新注册监听并重建通知。
 */
class LiveUpdateService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? AIFreegripApp
        if (app == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        // 先挂前台通知（必须在 startForegroundService 后 5 秒内调用，否则系统会抛 ANR）
        val notification = app.currentLiveUpdateNotification()
        if (notification == null) {
            // 设备不支持或开关已关闭 → 无需常驻通知，直接退出
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForegroundCompat(notification)
        } catch (t: Throwable) {
            // 未授予 POST_NOTIFICATIONS 时 startForeground 会抛 SecurityException；
            // 此时必须 stopSelf，否则系统会在 5 秒后判定为 ANR 并崩溃。
            Log.w(TAG, "startForeground failed", t)
            stopSelf()
            return START_NOT_STICKY
        }

        // 确保监听器已注册（服务被系统重建后需要重新注册）
        app.ensureLiveUpdateListenerRegistered()

        // START_STICKY：进程被回收后系统会重建服务 → 重新注册监听、重建通知
        return START_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy")
        super.onDestroy()
    }

    /**
     * `startForeground` 的类型化重载。
     *
     * API 34+ 必须声明前台服务类型，否则 `startForeground` 会抛
     * `MissingForegroundServiceTypeException`。这里用 `specialUse`：
     * 握持检测是本程序自有的、无法归入其他既有类型的能力，
     * 需在 manifest 中额外声明 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 说明用途。
     *
     * 本工程 minSdk=36（≥34），故类型化重载恒可用，无需版本分支。
     */
    private fun startForegroundCompat(notification: Notification) {
        startForeground(
            LiveUpdateController.NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    companion object {
        private const val TAG = "LiveUpdateService"

        /**
         * 启动实况通知前台服务。
         *
         * 必须在**前台**调用（Android 12+ 禁止后台启动 FGS），因此调用方要保证
         * 此时有可见界面（如用户刚打开应用或在设置页开启开关）。
         */
        fun start(context: Context) {
            val intent = Intent(context, LiveUpdateService::class.java)
            context.startForegroundService(intent)
        }

        /** 停止实况通知前台服务（用户关闭开关时调用）。 */
        fun stop(context: Context) {
            context.stopService(Intent(context, LiveUpdateService::class.java))
        }
    }
}
