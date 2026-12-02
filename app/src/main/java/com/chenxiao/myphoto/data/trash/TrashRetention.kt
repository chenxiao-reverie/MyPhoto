package com.chenxiao.myphoto.data.trash

import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

/**
 * 回收站保留期核心逻辑（方案书 §16.5，M4-T2）：
 * 每次运行：① 保留期「永久」直接结束；② trashedAt + 保留期 ≤ now 的项彻底删除（复用 TrashRepository.deleteForever）
 * 并发「已删除」通知；③ 剩余天数 1..[WARN_DAYS] 的项发「即将删除」通知（由 TrashNotifier 内部去重）。
 * 由 TrashRetentionWorker（每日 + 启动即时）调用；now 可注入便于单测。
 */
@Singleton
class TrashRetention @Inject constructor(
    private val trashRepository: TrashRepository,
    private val settings: AppSettings,
    private val notifier: TrashNotifier
) {
    data class Outcome(val deleted: Int, val expiringSoon: Int, val retentionDays: Int?)

    suspend fun runOnce(now: Long = System.currentTimeMillis()): Outcome {
        val days = settings.retentionDaysSync() ?: return Outcome(0, 0, null)
        val trashed = trashRepository.getTrashed()
        if (trashed.isEmpty()) return Outcome(0, 0, days)

        val expired = trashed.filter { isExpired(it, days, now) }
        val deleted = if (expired.isNotEmpty()) {
            trashRepository.deleteForever(expired.map { it.id }).done
        } else 0
        if (deleted > 0) notifier.notifyDeleted(deleted)

        val expiring = trashed
            .filter { it !in expired }
            .count { remainingDays(it, days, now) in 1..WARN_DAYS }
        if (expiring > 0) notifier.notifyExpiring(expiring, days)

        return Outcome(deleted, expiring, days)
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val WARN_DAYS = 3

        /** 到期时刻 = 移入时间 + 保留期 */
        fun expireAt(item: MediaItem, days: Int): Long =
            (item.trashedAt ?: 0L) + days * DAY_MS

        /** 是否到期：now ≥ 到期时刻 */
        fun isExpired(item: MediaItem, days: Int, now: Long): Boolean =
            now >= expireAt(item, days)

        /**
         * 剩余天数（向上取整，不足一天算 1 天；已到期为 0）。
         * 示例：保留 30 天、移入 29.5 天 → 剩余 1；移入恰好 30 天 → 0（到期）。
         */
        fun remainingDays(item: MediaItem, days: Int, now: Long): Int {
            val left = expireAt(item, days) - now
            if (left <= 0) return 0
            return ceil(left.toDouble() / DAY_MS).toInt()
        }

        /** 行 2 / 横幅文案：永久 → "永久保留"；否则 "剩余 N 天" */
        fun remainingLabel(item: MediaItem, days: Int?, now: Long): String =
            if (days == null) "永久保留" else "剩余 ${remainingDays(item, days, now)} 天"
    }
}

/** 回收站通知出口（SystemTrashNotifier 走系统通知；单测用内存假实现） */
interface TrashNotifier {
    /** 到期文件已彻底删除（每次有删除都发） */
    fun notifyDeleted(count: Int)

    /** 到期前 [TrashRetention.WARN_DAYS] 天内即将删除（实现内按日去重） */
    fun notifyExpiring(count: Int, retentionDays: Int)
}
