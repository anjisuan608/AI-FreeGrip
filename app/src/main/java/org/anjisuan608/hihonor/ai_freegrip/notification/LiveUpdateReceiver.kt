package org.anjisuan608.hihonor.ai_freegrip.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import org.anjisuan608.hihonor.ai_freegrip.AIFreegripApp

/**
 * 实况通知按钮的广播接收端：处理卡片上的「重新检测 / 刷新状态」。
 *
 * 通知按钮必须能在**应用未启动**时也能工作，因此用显式广播（PendingIntent 指向本类）
 * 而非依赖 Activity 生命周期：
 * - [LiveUpdateController.ACTION_RECHECK]：重新查询设备支持状态并重新注册监听，
 *   随后立即刷新通知内容（与 App 内「尝试重新检测」同一套逻辑）；
 * - [LiveUpdateController.ACTION_REFRESH]：仅重新读取当前状态并刷新通知。
 *
 * ⚠️ 本接收器由 [LiveUpdateController] 内部以显式 Intent 调用，
 * 不导出（manifest 中 `exported="false"`），不会被外部应用触发。
 */
class LiveUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? AIFreegripApp ?: return
        when (intent.action) {
            LiveUpdateController.ACTION_RECHECK -> {
                Log.i(TAG, "live update action: recheck")
                app.recheckSupport()
            }

            LiveUpdateController.ACTION_REFRESH -> {
                Log.i(TAG, "live update action: refresh")
                app.refreshLiveUpdate()
            }

            LiveUpdateController.ACTION_DISMISSED -> {
                // 官方要求：用户划掉实况通知后不要再发回来。
                // 前台服务若继续运行，系统会把常驻通知重新贴回——故一并停止服务，
                // 让「划掉」真正生效，直到用户下次主动打开应用。
                Log.i(TAG, "live update dismissed by user")
                app.onLiveUpdateDismissed()
                LiveUpdateService.stop(context)
            }

            else -> Log.w(TAG, "unknown action: ${intent.action}")
        }
    }

    private companion object {
        const val TAG = "LiveUpdateReceiver"
    }
}
