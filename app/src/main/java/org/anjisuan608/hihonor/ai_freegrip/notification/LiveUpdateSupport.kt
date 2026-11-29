package org.anjisuan608.hihonor.ai_freegrip.notification

import android.os.Build

/**
 * 实况通知（Live Update）的可用性判定。
 *
 * 平台的实况通知（promoted ongoing notification）要求 **Android 16 / API 36** 及以上；
 * 本工程当前 minSdk=36，故实况通知始终可用。
 *
 * 但工程规划中保留了「未来可能下调 minSdk 到 36 以下」的可能，因此这里用
 * **单一常量**集中判定，不把版本判断散落到 UI 与控制器各处：
 * - [MIN_SDK_FOR_LIVE_UPDATE] = 36：低于该 API 级别的设备不支持实况通知；
 * - 下调 minSdk 后，只需把该常量与 [isSupported] 的判定同步调整，
 *   设置页会自动把开关置灰并呈现为关闭，屏蔽该功能以改善兼容性。
 *
 * 该判定同时被三处使用：通知控制器（不发布）、前台服务（不启动）、
 * 设置页（开关置灰）。
 */
object LiveUpdateSupport {

    /** 实况通知所需的最低 API 级别（Android 16 / API 36）。 */
    const val MIN_SDK_FOR_LIVE_UPDATE = 36

    /**
     * 当前设备是否支持实况通知。
     *
     * API 36 以下没有 promoted ongoing 通知机制，调用相关 API 会退化甚至抛异常，
     * 故整条链路（发布通知 + 设置页开关）都以此为准。
     */
    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= MIN_SDK_FOR_LIVE_UPDATE
}
