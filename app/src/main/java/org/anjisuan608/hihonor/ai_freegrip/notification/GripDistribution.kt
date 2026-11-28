package org.anjisuan608.hihonor.ai_freegrip.notification

import org.anjisuan608.hihonor.ai_freegrip.grip.GripState

/**
 * 握持状态比例统计——实况通知卡片里「各握持状态占比」的滚动统计。
 *
 * 官方对实况通知卡片的推荐做法是用 `ProgressStyle` 的 **segments（分段）** 表达
 * 一段旅程的不同阶段/类别，并配 `trackerIcon` 指示当前位置。本类把最近一段时间内
 * 观测到的握姿分布，换算成 5 个固定 segment 的长度，供
 * [LiveUpdateController] 渲染成一条「握持状态比例条」。
 *
 * 设计要点：
 * - **滑动窗口**而非累计计数：累计会让久前的分布长期占据比例条，失去实时意义；
 * - **未知态不计入比例**：未识别是「读不到」，不是一种握姿，占比里单列会误导；
 * - 线程安全：统计来自 SDK 回调（系统设备事件线程），读取来自主线程。
 */
class GripDistribution(private val windowSize: Int = DEFAULT_WINDOW) {

    /** 窗口内各握姿的计数（按 [GripState] 顺序）。 */
    private val counts = IntArray(GripState.entries.size)

    /** 当前窗口内的样本总数。 */
    private var total = 0

    /** 环形缓冲，保存最近的样本顺序，便于淘汰最旧的。 */
    private val samples = ArrayDeque<GripState>(windowSize)

    /**
     * 记录一次握姿观测。
     *
     * @param state 真实握姿（模拟器不参与）
     */
    @Synchronized
    fun record(state: GripState) {
        // 未识别不计比例：它是「读不到」而非一种握姿
        if (state == GripState.Unknown) return
        if (samples.size >= windowSize) {
            val oldest = samples.removeFirst()
            counts[oldest.ordinal]--
            total--
        }
        samples.addLast(state)
        counts[state.ordinal]++
        total++
    }

    /**
     * 当前各握姿的比例（按 [GripState] 顺序，返回 0f~1f）。
     *
     * 无样本时全部为 0f。
     */
    @Synchronized
    fun ratios(): FloatArray {
        val out = FloatArray(GripState.entries.size)
        if (total == 0) return out
        for (i in out.indices) {
            out[i] = counts[i].toFloat() / total
        }
        return out
    }

    /** 当前窗口样本总数。 */
    @Synchronized
    fun sampleCount(): Int = total

    /** 清空统计（重新检测 / 用户切换时重置，避免混入旧数据）。 */
    @Synchronized
    fun reset() {
        counts.fill(0)
        total = 0
        samples.clear()
    }

    private companion object {
        /** 滑动窗口大小：约覆盖最近几十次握姿变化，足以反映分布又不至于响应迟钝。 */
        const val DEFAULT_WINDOW = 60
    }
}
