package com.chenxiao.myphoto.ui.gallery

import com.chenxiao.myphoto.data.db.MediaItem
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 日期分组键与分组头文案（P1：分组头「今天 · 12 月 1 日」+「N 项」）。
 * dayKey 与 DAO observeDayCounts 的 strftime('%Y-%m-%d', …, 'localtime') 保持一致。
 */
private val DAY_KEY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

fun formatDateKey(epochMs: Long): String {
    val date = java.time.Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
    return date.format(DAY_KEY_FMT)
}

fun MediaItem.dateKey(): String = formatDateKey(dateTaken)

fun parseDayKey(dayKey: String): LocalDate = LocalDate.parse(dayKey, DAY_KEY_FMT)

/** 分组头标题：今天 / 昨天 / 当年「M月d日」/ 跨年「yyyy年M月d日」 */
fun dayHeaderTitle(dayKey: String, today: LocalDate = LocalDate.now()): String {
    val date = parseDayKey(dayKey)
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> {
            val m = date.monthValue
            val d = date.dayOfMonth
            if (date.year == today.year) "${m}月${d}日" else "${date.year}年${m}月${d}日"
        }
    }
}

/** 分组头副标题：今天 · 12 月 1 日 */
fun dayHeaderSubtitle(dayKey: String): String {
    val date = parseDayKey(dayKey)
    return "${date.monthValue} 月 ${date.dayOfMonth} 日"
}
