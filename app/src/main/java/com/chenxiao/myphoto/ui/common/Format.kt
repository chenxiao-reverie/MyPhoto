package com.chenxiao.myphoto.ui.common

import java.util.Locale

/**
 * 展示格式化工具（t.num 数值规范：表格数字）。
 */
object Format {

    /** 12345678 → "11.8 MB"；42.6 GB 级别保留 1 位小数 */
    fun bytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1 -> "%.1f GB".format(Locale.US, gb)
            mb >= 1 -> "%.1f MB".format(Locale.US, mb)
            kb >= 1 -> "%.0f KB".format(Locale.US, kb)
            else -> "$bytes B"
        }
    }

    /** 计数千分位：12345 → "12,345" */
    fun count(n: Int): String = String.format(Locale.getDefault(), "%,d", n)

    /** 分辨率 "4000 × 3000"；未知 → "—" */
    fun resolution(width: Int, height: Int): String =
        if (width > 0 && height > 0) "$width × $height" else "—"
}
