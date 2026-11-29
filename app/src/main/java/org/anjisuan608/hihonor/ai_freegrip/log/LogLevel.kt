package org.anjisuan608.hihonor.ai_freegrip.log

import org.anjisuan608.hihonor.ai_freegrip.grip.GripSupportStatus

/**
 * 日志级别——对应图中的 5 个可点击筛选按钮。
 *
 * 与常见日志体系的对应关系：
 * - [FATAL] 致命：SDK 报告的「其他错误」（错误码 4）等无法继续工作的情形；
 * - [ERROR] 错误：SDK 报告的「设备不支持」「开关关闭」「无权限」等能力缺失；
 * - [WARN]  警告：**本应用自身**的权限/配置问题（如启用了实况通知但未授予通知权限），
 *   与 SDK 无关但会影响功能；
 * - [INFO]  信息：传感器读取到的握持状态（正常业务流水）；
 * - [DEBUG] 调试：模拟器的操作等开发者关注的过程细节。
 *
 * 顺序即严重程度从高到低，UI 上按此顺序排列按钮。
 */
enum class LogLevel {
    FATAL,
    ERROR,
    WARN,
    INFO,
    DEBUG;

    companion object {
        /**
         * SDK 支持状态错误码 → 日志级别。
         *
         * 依据 AGENTS.md 2.3 的官方错误码与处理建议：
         * - 0 支持 → 不是错误；
         * - 1 设备不支持 → 能力缺失（ERROR）；
         * - 2 开关关闭 → 能力缺失（ERROR）；
         * - 3 无权限 → 能力缺失（ERROR）；
         * - 4 其他错误 → 无法继续工作（FATAL）。
         */
        fun fromSupportCode(code: Int): LogLevel = when (code) {
            4 -> FATAL
            1, 2, 3 -> ERROR
            else -> INFO
        }

        /**
         * SDK 支持状态 → 日志级别。
         *
         * 与 [fromSupportCode] 同源，但直接接收状态枚举，避免调用方自己取 `sdkValue`。
         */
        fun fromSupportStatus(status: GripSupportStatus): LogLevel =
            fromSupportCode(status.sdkValue)
    }
}
