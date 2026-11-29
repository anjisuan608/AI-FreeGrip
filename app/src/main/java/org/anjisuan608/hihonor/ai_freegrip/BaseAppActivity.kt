package org.anjisuan608.hihonor.ai_freegrip

import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import org.anjisuan608.hihonor.ai_freegrip.ui.theme.AIFreegripTheme

/**
 * 四个界面 Activity 的公共基类：
 *
 * - 主题包裹 [AppTheme]：读 [AIFreegripApp] 的 darkMode/oledBlack 全局设置；
 * - 握持监听生命周期桥接（官方 2.4）：每个前台界面 onResume 注册、onPause 解注册。
 *   同屏同时只有一个 Activity，系统切换顺序为 A.pause → B.resume，
 *   repository 对重复注册幂等，界面轮换不会打断监听。
 *
 * ⚠️ **实况通知开启时例外**：onPause 不解注册监听器——实况通知要在应用退到后台时
 * 继续刷新状态栏胶囊/卡片，否则用户一回到桌面通知就冻结。详见
 * [AIFreegripApp.onPauseUnregister]。
 */
abstract class BaseAppActivity : ComponentActivity() {

    protected val app: AIFreegripApp
        get() = application as AIFreegripApp

    override fun onResume() {
        super.onResume()
        app.onResumeRegister()
        // 前台服务只能在有界面可见时启动（Android 12+ 禁止后台启动 FGS）；
        // 它保证退到桌面/锁屏后进程不被回收、传感器事件持续投递。
        app.startLiveUpdateService(this)
    }

    override fun onPause() {
        app.onPauseUnregister()
        super.onPause()
    }

    /** 全应用统一主题：深色三态解析 + OLED 纯黑覆盖。 */
    @Composable
    protected fun AppTheme(content: @Composable () -> Unit) {
        AIFreegripTheme(
            darkTheme = app.darkMode.resolvesToDark(isSystemInDarkTheme()),
            oledBlack = app.oledBlack,
            content = content,
        )
    }
}
