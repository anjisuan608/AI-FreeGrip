package org.anjisuan608.hihonor.ai_freegrip.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import org.anjisuan608.hihonor.ai_freegrip.R

/**
 * 底部导航四页面：主页（支持状态 + 演示）、模拟（模拟器 + 预期行为）、
 * 日志（应用内运行日志）、设置。
 *
 * 「关于」不再是 tab：它是设置页里的一个入口项，点开后作为设置的子页面
 * 展示（带返回），见 MainActivity 的 `showAbout` 状态。
 *
 * 导航只用 [AppPage] 枚举 + Compose state 切换，不引入导航库
 * （AGENTS.md 第 4 节：单 Activity 演示程序，避免过度设计）。
 */
enum class AppPage(
    @param:StringRes val labelRes: Int,
    @param:StringRes val titleRes: Int,
    val icon: ImageVector,
) {
    /** 主页：设备支持模块 + 演示模块。 */
    Home(R.string.nav_home, R.string.main_title, Icons.Filled.Home),

    /** 模拟：演示模拟器 + 预期行为演示区。 */
    Simulator(R.string.nav_simulator, R.string.sim_page_title, Icons.Filled.Build),

    /** 日志：应用内运行日志（查看 / 筛选 / 导出 / 清除）。
     *  用 drawable `ic_shortcut_log.xml`（MD3 官网 `list` filled 路径，圆点用 Q 曲线）
     *  替代库版 `Icons.AutoMirrored.Filled.List`，保证观感与官网一致。 */
    Log(R.string.nav_log, R.string.log_page_title, Icons.AutoMirrored.Filled.List),

    /** 设置：深色模式/OLED/语言 + 关于入口。 */
    Settings(R.string.nav_settings, R.string.settings_title, Icons.Filled.Settings),
}
