package com.chenxiao.myphoto.data.settings

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 应用设置存储（方案书 §13 `settings/`，§14 写的是 DataStore Preferences）。
 * DataStore 不在任务书 §3.1 依赖白名单且本机离线无缓存 → M4-T2 先用 SharedPreferences（零依赖），
 * 保留期读写接口按「可替换实现」设计；M8-T2 设置页统一时若引入 DataStore 再迁移（台账 §9.3）。
 *
 * 保留期口径（方案书 §16.5）：7 / 30 / 90 天 / 永久；null 表示永久；未设置为默认 30 天。
 */
interface AppSettings {
    /** 回收站保留期天数；null = 永久 */
    val retentionDays: Flow<Int?>

    fun retentionDaysSync(): Int?

    suspend fun setRetentionDays(days: Int?)

    /** 已向用户请求过一次通知权限（避免每次进回收站都弹系统弹窗） */
    fun notificationPromptShown(): Boolean

    fun markNotificationPromptShown()

    /** 上次发「即将删除」提醒的时间戳（提醒去重，20 小时内不重复） */
    fun lastExpiringNoticeAt(): Long

    fun setLastExpiringNoticeAt(now: Long)

    companion object {
        const val DEFAULT_DAYS = 30
        val OPTIONS: List<Int?> = listOf(7, 30, 90, null)

        fun label(days: Int?): String = if (days == null) "永久" else "$days 天"
    }
}

@Singleton
class SharedPrefsAppSettings @Inject constructor(
    @ApplicationContext context: Context
) : AppSettings {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("myphoto_settings", Context.MODE_PRIVATE)

    override val retentionDays: Flow<Int?> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_RETENTION) trySend(readRetention())
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        trySend(readRetention())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    override fun retentionDaysSync(): Int? = readRetention()

    override suspend fun setRetentionDays(days: Int?) {
        prefs.edit().putInt(KEY_RETENTION, days ?: FOREVER).apply()
    }

    override fun notificationPromptShown(): Boolean =
        prefs.getBoolean(KEY_NOTIF_PROMPTED, false)

    override fun markNotificationPromptShown() {
        prefs.edit().putBoolean(KEY_NOTIF_PROMPTED, true).apply()
    }

    override fun lastExpiringNoticeAt(): Long = prefs.getLong(KEY_LAST_NOTICE, 0L)

    override fun setLastExpiringNoticeAt(now: Long) {
        prefs.edit().putLong(KEY_LAST_NOTICE, now).apply()
    }

    private fun readRetention(): Int? {
        if (!prefs.contains(KEY_RETENTION)) return AppSettings.DEFAULT_DAYS
        val v = prefs.getInt(KEY_RETENTION, FOREVER)
        return if (v == FOREVER) null else v
    }

    private companion object {
        const val KEY_RETENTION = "trash_retention_days"
        const val KEY_NOTIF_PROMPTED = "trash_notification_prompted"
        const val KEY_LAST_NOTICE = "trash_last_expiring_notice_at"
        const val FOREVER = -1
    }
}
