package org.anjisuan608.hihonor.ai_freegrip.notification

import org.anjisuan608.hihonor.ai_freegrip.grip.GripState
import org.anjisuan608.hihonor.ai_freegrip.grip.GripSupportStatus

/**
 * 实况通知（Live Update）的内容快照——通知层的**唯一输入**。
 *
 * 与 UI 层的 `GripUiState` 解耦：本快照只描述「通知要显示什么」，
 * 不含任何 Compose/Android View 依赖，便于单独推理通知的两种形态：
 *
 * - **胶囊态**（状态栏 chip）：左侧是预留的透明底 smallIcon，
 *   右侧是 [shortLabel] 这类极短文案；
 * - **卡片态**（通知栏展开）：完整状态文案 + 握持状态比例条 + 错误时的操作按钮。
 *
 * @param grip 真实握姿（**不受模拟器影响**）
 * @param support 设备支持状态；非 [GripSupportStatus.Supported] 即视为异常/错误
 * @param distribution 近期握持状态比例（各握姿占比，用于卡片的比例条）
 */
data class LiveUpdateSnapshot(
    val grip: GripState,
    val support: GripSupportStatus,
    val distribution: FloatArray = FloatArray(GripState.entries.size),
) {
    /** 是否处于异常/错误状态（设备不支持、开关关闭、无权限、其他错误）。 */
    val isError: Boolean
        get() = support != GripSupportStatus.Supported

    /**
     * 是否是「AI 随心握未开启」（官方错误码 2）。
     *
     * 该状态有专门的系统设置入口，卡片要额外给出「打开设置」按钮。
     */
    val isSettingOff: Boolean
        get() = support == GripSupportStatus.SettingOff

    // data class 的 equals/hashCode 需覆盖数组字段，否则比例数组按引用比较
    override fun equals(other: Any?): Boolean {        if (this === other) return true
        if (other !is LiveUpdateSnapshot) return false
        return grip == other.grip &&
            support == other.support &&
            distribution.contentEquals(other.distribution)
    }

    override fun hashCode(): Int {
        var result = grip.hashCode()
        result = 31 * result + support.hashCode()
        result = 31 * result + distribution.contentHashCode()
        return result
    }
}
