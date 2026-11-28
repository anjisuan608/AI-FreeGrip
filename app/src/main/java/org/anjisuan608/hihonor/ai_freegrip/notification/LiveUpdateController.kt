package org.anjisuan608.hihonor.ai_freegrip.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import org.anjisuan608.hihonor.ai_freegrip.R
import org.anjisuan608.hihonor.ai_freegrip.grip.GripState

/**
 * 实况通知（Live Update）控制器——通知构建与更新的**唯一出口**。
 *
 * 两种形态（Android 16 / API 36 的 promoted ongoing 通知）：
 * - **胶囊**：状态栏收起时系统显示的小胶囊。左侧是 smallIcon（预留的透明底剪影
 *   [R.drawable.ic_notification]），右侧是 `shortCriticalText`（本类给出的极短文案）。
 * - **卡片**：通知栏展开后的完整卡片，显示完整握持状态文案；出错时额外挂操作按钮。
 *
 * 官方对 promoted 通知的硬性要求（缺一则系统不提升为实况通知）：
 * 1. 样式必须是 Standard / BigTextStyle / CallStyle / ProgressStyle / MetricStyle 之一；
 * 2. manifest 必须声明 `android.permission.POST_PROMOTED_NOTIFICATIONS`（非运行时权限）；
 * 3. 必须请求提升（`setRequestPromotedOngoing`）；
 * 4. 必须是 ongoing；
 * 5. 必须有 contentTitle；
 * 6. 不能有自定义 RemoteViews、不能是分组 summary、不能 setColorized(true)；
 * 7. 通知渠道 importance 不能是 IMPORTANCE_MIN。
 *
 * ⚠️ **版本兼容**：`Notification.Builder.setRequestPromotedOngoing` 是 API **36.1** 才有的方法，
 * 在 36.0 上直接调用会抛 `NoSuchMethodError`。因此本类统一用
 * `NotificationCompat.Builder.setRequestPromotedOngoing()`——androidx 内部统一走 extras 键
 * `android.requestPromotedOngoing`，36.0 / 36.1+ 行为一致。同理 `setShortCriticalText`
 * 在 36+ 走平台实现，低于 36 走 extras 键。
 */
class LiveUpdateController(private val context: Context) {

    private val manager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /**
     * 上一次发布时是否处于错误态。
     *
     * 用于实现需求里的展开规则：
     * - 胶囊态下**首次**遇到错误 → 更新通知时重置提醒状态（再次提醒），
     *   让卡片带着错误详情与操作按钮展开出来；
     * - 上一次本来就是错误态 → 本次回到胶囊态**不展开**，也不再重复提醒。
     */
    private var lastPublishedWasError = false

    /**
     * 用户是否已划掉这条实况通知。
     *
     * 官方明确要求："Don't repost Live Updates that the user dismissed."
     * 划掉后停止发布，直到用户重新进入应用（[resumeAfterDismiss]）或重新开启开关。
     */
    private var dismissedByUser = false

    /**
     * 当前是否允许发布实况通知。
     *
     * `NotificationManagerCompat.canPostPromotedNotifications()`（官方 API）：
     * 用户可以在系统设置里关闭本应用的实况通知，此时系统不会提升通知。
     * 该方法同时反映「通知权限 + 实况通知开关」两处状态。
     */
    fun canPostPromoted(): Boolean =
        NotificationManagerCompat.from(context).canPostPromotedNotifications()

    /**
     * 发布/更新实况通知。
     *
     * @param snapshot 当前真实握姿 + 支持状态（**只跟随真实传感器，不受模拟器影响**）
     */
    fun publish(snapshot: LiveUpdateSnapshot) {
        // API 36 以下没有 promoted ongoing 机制，直接不发布（见 LiveUpdateSupport）
        if (!LiveUpdateSupport.isSupported) {
            cancel()
            return
        }
        // 官方要求：用户划掉实况通知后不要再发回来（否则用户每次下滑都会被通知弹回）。
        // 被划掉后停止发布，直到用户下次主动打开应用（[resumeAfterDismiss]）或重新开启开关。
        if (dismissedByUser) return

        val isError = snapshot.isError
        // 仅「胶囊 → 错误」这一跳需要重置提醒状态（重新提醒，卡片带错误详情展开）；
        // 「错误 → 胶囊」以及错误态内的重复更新都不再提醒，避免打扰。
        val justEnteredError = isError && !lastPublishedWasError

        val notification = buildNotification(snapshot, justEnteredError)
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            // 未授予 POST_NOTIFICATIONS 等场景下 notify 可能失败，绝不让它冒泡到 UI
            Log.w(TAG, "notify live update failed", t)
            return
        }
        lastPublishedWasError = isError
    }

    /** 取消实况通知（用户关闭开关、或设备不支持时调用）。 */
    fun cancel() {
        manager.cancel(NOTIFICATION_ID)
        lastPublishedWasError = false
        dismissedByUser = false
    }

    /**
     * 用户重新进入应用后恢复发布。
     *
     * 用户划掉通知后（[dismissedByUser]）不再自动弹回；用户主动打开应用
     * 视为重新关注，恢复发布。
     */
    fun resumeAfterDismiss() {
        dismissedByUser = false
    }

    /** 通知被用户划掉时由 [LiveUpdateReceiver] 调用。 */
    fun onDismissedByUser() {
        dismissedByUser = true
    }

    // ------------------------------------------------------------------
    // 内部构建
    // ------------------------------------------------------------------

    private fun buildNotification(
        snapshot: LiveUpdateSnapshot,
        justEnteredError: Boolean,
    ): Notification {
        ensureChannel()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            // 常态下更新不重复提醒；仅「首次进入错误态」时重置提醒状态，让卡片展开
            .setOnlyAlertOnce(!justEnteredError)
            .setShowWhen(false)
            .setWhen(System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(context.getString(R.string.live_update_title))
            // 请求提升为实况通知（promoted ongoing）
            .setRequestPromotedOngoing(true)

        // 胶囊右侧：极短状态词
        builder.setShortCriticalText(context.getString(shortLabelOf(snapshot)))
        // 卡片正文：完整状态（正常态=完整握姿；错误态=官方引导文案）
        val body = context.getString(bodyOf(snapshot))
        builder.setContentText(body)

        // 卡片样式：正常态用 ProgressStyle 呈现「握持状态比例条」（官方推荐用
        // segments 表达不同类别 + trackerIcon 指示当前位置）；错误态用 BigTextStyle
        // 展示引导文案（比例条在错误时没有意义）。
        builder.setStyle(
            if (snapshot.isError) {
                NotificationCompat.BigTextStyle().bigText(body)
            } else {
                progressStyle(snapshot)
            }
        )

        // 点击通知主体 → 打开应用（查看详细）
        builder.setContentIntent(contentIntent())
        // 官方要求：用户划掉通知后不要再发回来 → 用 deleteIntent 感知划掉
        builder.setDeleteIntent(dismissIntent())

        if (snapshot.isError) {
            // 错误态：卡片带操作按钮
            if (snapshot.isSettingOff) {
                // AI 随心握未开启：三个按钮 —— 打开设置 / 刷新状态 / 查看详细
                builder.addAction(action(R.string.live_action_open_settings, openSettingsIntent()))
                builder.addAction(action(R.string.live_action_refresh, broadcastIntent(ACTION_REFRESH)))
                builder.addAction(action(R.string.live_action_details, contentIntent()))
            } else {
                // 一般异常：重新检测 + 查看详细
                builder.addAction(action(R.string.live_action_recheck, broadcastIntent(ACTION_RECHECK)))
                builder.addAction(action(R.string.live_action_details, contentIntent()))
            }
        }

        return builder.build()
    }

    /**
     * 卡片的「握持状态比例条」。
     *
     * 官方推荐用 `ProgressStyle` 的 segments 表达一段旅程的不同类别，并用
     * trackerIcon 指示当前位置——这里正好对应需求里的「显示完整的握持状态，
     * 比例 左手握持、右手握持、双手握持、未握持、未识别」：
     * - 5 个 segment 分别对应 5 种握姿，长度 = 近期观测占比；
     * - trackerIcon 用预留的 [R.drawable.ic_live_tracker]，停在当前握姿所在段；
     * - 尚无样本时给一个确定长度（而非空条），避免官方文档所说的「empty state」。
     */
    private fun progressStyle(snapshot: LiveUpdateSnapshot): NotificationCompat.ProgressStyle {
        val ratios = snapshot.distribution
        val segments = mutableListOf<NotificationCompat.ProgressStyle.Segment>()
        var cumulative = 0
        GripState.entries.forEachIndexed { index, state ->
            // 未识别不参与比例统计（它是「读不到」而非一种握姿）
            if (state == GripState.Unknown) return@forEachIndexed
            val ratio = ratios.getOrElse(index) { 0f }
            // 每种握姿至少留 1 单位长度，保证该类别在条上可见
            val length = maxOf(1, (ratio * TOTAL_SCALE).toInt())
            cumulative += length
            segments.add(
                NotificationCompat.ProgressStyle.Segment(length)
                    .setColor(segmentColor(state))
            )
        }
        if (segments.isEmpty()) {
            segments.add(
                NotificationCompat.ProgressStyle.Segment(TOTAL_SCALE)
                    .setColor(segmentColor(GripState.Unknown))
            )
            cumulative = TOTAL_SCALE
        }
        return NotificationCompat.ProgressStyle()
            .setProgressSegments(segments)
            .setProgress(cumulative)
            .setProgressTrackerIcon(
                IconCompat.createWithResource(context, R.drawable.ic_live_tracker)
            )
    }

    /** 各握姿在比例条上的配色（与 App 内语义一致：左=绿 / 右=蓝 / 双手=紫 / 未握持=灰）。 */
    private fun segmentColor(state: GripState): Int = when (state) {
        GripState.LeftHand -> 0xFF4CAF50.toInt()
        GripState.RightHand -> 0xFF2196F3.toInt()
        GripState.BothHands -> 0xFF9C27B0.toInt()
        GripState.NotHeld -> 0xFF9E9E9E.toInt()
        GripState.Unknown -> 0xFFFF9800.toInt()
    }

    /** 胶囊（状态栏）右侧的极短文案。 */
    private fun shortLabelOf(snapshot: LiveUpdateSnapshot): Int = when {
        snapshot.isError -> R.string.live_short_error
        snapshot.grip == GripState.LeftHand -> R.string.live_short_left
        snapshot.grip == GripState.RightHand -> R.string.live_short_right
        snapshot.grip == GripState.BothHands -> R.string.live_short_both
        snapshot.grip == GripState.NotHeld -> R.string.live_short_none
        else -> R.string.live_short_unknown
    }

    /**
     * 卡片正文的完整文案。
     *
     * 正常态复用主页已有的握姿文案（左手握持 / 右手握持 / 双手握持 / 未握持 / 未识别），
     * 保证卡片与 App 内显示完全一致；错误态复用官方引导文案（含设置路径）。
     */
    private fun bodyOf(snapshot: LiveUpdateSnapshot): Int = when {
        snapshot.isError -> snapshot.support.guideRes
        snapshot.grip == GripState.LeftHand -> R.string.grip_state_left_hand
        snapshot.grip == GripState.RightHand -> R.string.grip_state_right_hand
        snapshot.grip == GripState.BothHands -> R.string.grip_state_both_hands
        snapshot.grip == GripState.NotHeld -> R.string.grip_state_not_held
        else -> R.string.grip_state_unknown
    }

    private fun action(titleRes: Int, intent: PendingIntent): NotificationCompat.Action =
        NotificationCompat.Action.Builder(
            R.drawable.ic_notification,
            context.getString(titleRes),
            intent,
        ).build()

    private fun ensureChannel() {
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.live_update_channel_name),
                // 官方要求：实况通知渠道的 importance 不能是 IMPORTANCE_MIN
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.live_update_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /** 点击通知主体 → 打开应用（查看详细）。 */
    private fun contentIntent(): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, Class.forName(MAIN_ACTIVITY))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            REQUEST_CONTENT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 打开系统设置（AI 随心握开关所在处，用户按引导文案自行进入）。 */
    private fun openSettingsIntent(): PendingIntent {
        val intent = Intent(android.provider.Settings.ACTION_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            REQUEST_SETTINGS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 通知按钮 → 广播到 [LiveUpdateReceiver]（重新检测 / 刷新状态）。 */
    private fun broadcastIntent(action: String): PendingIntent {
        val intent = Intent(context, LiveUpdateReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 用户划掉通知 → 广播到 [LiveUpdateReceiver]（ACTION_DISMISSED）。 */
    private fun dismissIntent(): PendingIntent {
        val intent = Intent(context, LiveUpdateReceiver::class.java)
            .setAction(ACTION_DISMISSED)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_DISMISSED,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "LiveUpdateController"

        /** 通知 ID：固定值，更新时复用同一条通知。 */
        const val NOTIFICATION_ID = 1001

        /** 通知渠道 ID。 */
        const val CHANNEL_ID = "live_grip_update"

        /** 通知按钮 action：重新检测支持状态。 */
        const val ACTION_RECHECK = "org.anjisuan608.hihonor.ai_freegrip.action.RECHECK"

        /** 通知按钮 action：刷新当前状态。 */
        const val ACTION_REFRESH = "org.anjisuan608.hihonor.ai_freegrip.action.REFRESH"

        /** 通知被用户划掉时的 action（官方要求感知划掉，避免重新发布）。 */
        const val ACTION_DISMISSED = "org.anjisuan608.hihonor.ai_freegrip.action.DISMISSED"

        private const val MAIN_ACTIVITY =
            "org.anjisuan608.hihonor.ai_freegrip.MainActivity"

        private const val REQUEST_CONTENT = 1
        private const val REQUEST_SETTINGS = 2
        private const val REQUEST_DISMISSED = 3

        /** 比例条总长度刻度（各段长度按占比乘以此值换算）。 */
        private const val TOTAL_SCALE = 100
    }
}
