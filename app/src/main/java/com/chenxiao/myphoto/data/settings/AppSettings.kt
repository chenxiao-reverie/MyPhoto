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
 * DataStore 不在任务书 §3.1 白名单且本机离线无缓存 → M4-T2 先用 SharedPreferences（零依赖），
 * 保留期读写接口按「可替换实现」设计；M8-T2 设置页统一时若引入 DataStore 需先走阻塞流程并迁移该键（台账 §9.3）。
 *
 * 保留期口径（方案书 §16.5）：7 / 30 / 90 天 / 永久；null 表示永久；未设置为默认 30 天。
 *
 * v1.5（2026-12-02 用户裁决）：压缩功能整体移除 → 输出方式三态改名净化专用
 * （CompressOutputMode→SanitizeOutputMode、CompressSaveLocation→SanitizeSaveLocation，
 * 方法名 compressOutputMode→sanitizeOutputMode 等）；**prefs key 沿用存量值**
 * （compress_output_mode / compress_save_location）保存量兼容，已装设置不丢。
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

    // ---- 净化输出方式默认（方案书 v1.4 D14 重定义；三态语义不变，服务净化落盘）----
    /** 默认输出方式：ASK=每次询问 / OVERWRITE=覆盖原图（原图进回收站）/ SAVE_AS=另存副本 */
    val sanitizeOutputMode: Flow<SanitizeOutputMode>
    fun sanitizeOutputModeSync(): SanitizeOutputMode
    suspend fun setSanitizeOutputMode(mode: SanitizeOutputMode)

    /** 另存位置：SUFFIX=原目录加 _sanitized 后缀 / UNIFIED=MyPhotoSanitized 统一目录 */
    val sanitizeSaveLocation: Flow<SanitizeSaveLocation>
    fun sanitizeSaveLocationSync(): SanitizeSaveLocation
    suspend fun setSanitizeSaveLocation(location: SanitizeSaveLocation)

    // ---- M7 元数据净化开关（方案书 §16.9：与输出方式同组）----
    /** 净化时保留 GPS（默认 false = 去除） */
    val sanitizeKeepGps: Flow<Boolean>
    fun sanitizeKeepGpsSync(): Boolean
    suspend fun setSanitizeKeepGps(keep: Boolean)

    /** 净化时保留 IFD1 缩略图（默认 false = 去除） */
    val sanitizeKeepThumbnail: Flow<Boolean>
    fun sanitizeKeepThumbnailSync(): Boolean
    suspend fun setSanitizeKeepThumbnail(keep: Boolean)

    companion object {
        const val DEFAULT_DAYS = 30
        val OPTIONS: List<Int?> = listOf(7, 30, 90, null)

        fun label(days: Int?): String = if (days == null) "永久" else "$days 天"
    }
}

/**
 * 净化输出方式设置（原 CompressOutputMode，v1.5 改名）：
 * ASK 是"是否弹窗"的策略，OVERWRITE/SAVE_AS 才是落盘方式。
 * store 串不变（ASK/OVERWRITE/SAVE_AS）——存量 prefs 值直接兼容。
 */
enum class SanitizeOutputMode(val store: String, val label: String) {
    ASK("ASK", "每次询问（弹窗选择）"),
    OVERWRITE("OVERWRITE", "覆盖原图"),
    SAVE_AS("SAVE_AS", "另存副本");

    companion object {
        fun from(store: String?): SanitizeOutputMode =
            entries.firstOrNull { it.store == store } ?: ASK
    }
}

enum class SanitizeSaveLocation(val store: String, val label: String) {
    SUFFIX("SUFFIX", "原目录加 _sanitized 后缀"), UNIFIED("UNIFIED", "统一目录");

    companion object {
        fun from(store: String?): SanitizeSaveLocation =
            entries.firstOrNull { it.store == store } ?: SUFFIX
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

    override val sanitizeOutputMode: Flow<SanitizeOutputMode> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_OUTPUT_MODE) trySend(SanitizeOutputMode.from(prefs.getString(key, null)))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        trySend(SanitizeOutputMode.from(prefs.getString(KEY_OUTPUT_MODE, null)))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    override fun sanitizeOutputModeSync(): SanitizeOutputMode =
        SanitizeOutputMode.from(prefs.getString(KEY_OUTPUT_MODE, null))

    override suspend fun setSanitizeOutputMode(mode: SanitizeOutputMode) {
        prefs.edit().putString(KEY_OUTPUT_MODE, mode.store).apply()
    }

    override val sanitizeSaveLocation: Flow<SanitizeSaveLocation> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_SAVE_LOC) trySend(SanitizeSaveLocation.from(prefs.getString(key, null)))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        trySend(SanitizeSaveLocation.from(prefs.getString(KEY_SAVE_LOC, null)))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    override fun sanitizeSaveLocationSync(): SanitizeSaveLocation =
        SanitizeSaveLocation.from(prefs.getString(KEY_SAVE_LOC, null))

    override suspend fun setSanitizeSaveLocation(location: SanitizeSaveLocation) {
        prefs.edit().putString(KEY_SAVE_LOC, location.store).apply()
    }

    override val sanitizeKeepGps: Flow<Boolean> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_SANITIZE_GPS) trySend(prefs.getBoolean(key, false))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        trySend(prefs.getBoolean(KEY_SANITIZE_GPS, false))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    override fun sanitizeKeepGpsSync(): Boolean = prefs.getBoolean(KEY_SANITIZE_GPS, false)

    override suspend fun setSanitizeKeepGps(keep: Boolean) {
        prefs.edit().putBoolean(KEY_SANITIZE_GPS, keep).apply()
    }

    override val sanitizeKeepThumbnail: Flow<Boolean> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_SANITIZE_THUMB) trySend(prefs.getBoolean(key, false))
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        trySend(prefs.getBoolean(KEY_SANITIZE_THUMB, false))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    override fun sanitizeKeepThumbnailSync(): Boolean = prefs.getBoolean(KEY_SANITIZE_THUMB, false)

    override suspend fun setSanitizeKeepThumbnail(keep: Boolean) {
        prefs.edit().putBoolean(KEY_SANITIZE_THUMB, keep).apply()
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
        // v1.5：prefs key 沿用存量值（compress_output_mode / compress_save_location）保存量兼容
        const val KEY_OUTPUT_MODE = "compress_output_mode"
        const val KEY_SAVE_LOC = "compress_save_location"
        const val KEY_SANITIZE_GPS = "sanitize_keep_gps"
        const val KEY_SANITIZE_THUMB = "sanitize_keep_thumbnail"
        const val FOREVER = -1
    }
}
