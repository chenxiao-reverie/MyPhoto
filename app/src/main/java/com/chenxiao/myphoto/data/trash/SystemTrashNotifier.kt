package com.chenxiao.myphoto.data.trash

import android.Manifest
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chenxiao.myphoto.data.settings.AppSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 回收站系统通知（方案书 §16.5「到期前 3 天通知」）：
 * - 「即将删除」通知每日最多一次（20 小时内不重复，避免启动即时检查 + 每日 Worker 双触发刷屏）；
 * - 「已彻底删除」通知每次有删除即发，让用户知道保留期已生效；
 * - 未获 POST_NOTIFICATIONS（Android 13+）或系统通知关闭时静默跳过。
 * 渠道 "trash"（IMPORTANCE_DEFAULT），与 ScanWorker 的 "scan" 分开，便于用户单独关闭。
 */
@Singleton
class SystemTrashNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettings
) : TrashNotifier {

    companion object {
        const val CHANNEL_ID = "trash"
        const val NOTIF_ID_EXPIRING = 1002
        const val NOTIF_ID_DELETED = 1003
        private const val EXPIRING_REPEAT_GAP_MS = 20L * 60 * 60 * 1000
    }

    override fun notifyDeleted(count: Int) {
        if (!canNotify()) return
        ensureChannel()
        val text = if (count == 1) "1 个文件已超过回收站保留期，已彻底删除"
        else "$count 个文件已超过回收站保留期，已彻底删除"
        NotificationManagerCompat.from(context).notify(
            NOTIF_ID_DELETED,
            buildNotification(title = "回收站到期清理", text = text)
        )
    }

    override fun notifyExpiring(count: Int, retentionDays: Int) {
        if (!canNotify()) return
        val now = System.currentTimeMillis()
        if (now - settings.lastExpiringNoticeAt() < EXPIRING_REPEAT_GAP_MS) return
        settings.setLastExpiringNoticeAt(now)
        ensureChannel()
        val text = "回收站保留期 $retentionDays 天，$count 个文件将在 ${TrashRetention.WARN_DAYS} 天内自动彻底删除。" +
            "打开回收站可恢复。"
        NotificationManagerCompat.from(context).notify(
            NOTIF_ID_EXPIRING,
            buildNotification(title = "$count 个文件即将从回收站删除", text = text)
        )
    }

    private fun canNotify(): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "回收站", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun buildNotification(title: String, text: String): android.app.Notification {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pending = intent?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_delete)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
    }
}
