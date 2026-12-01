package com.chenxiao.myphoto.data.db

/**
 * 方案书 §15/§16 领域枚举（术语唯一来源，字符串落库）。
 */
object Categories {
    const val PHOTO = "PHOTO"
    const val RAW = "RAW"
    const val LIVE_PHOTO = "LIVE_PHOTO"
    const val VIDEO = "VIDEO"
    const val OTHER = "OTHER"
}

object LiveFormats {
    const val GCAMERA_CONTAINER = "GCAMERA_CONTAINER" // XMP GCamera:MotionPhoto + Container:Directory
    const val MICROVIDEO = "MICROVIDEO"               // XMP GCamera:MicroVideo:Offset
    const val SEF = "SEF"                             // 三星 SEF 尾标
    const val FTAIL = "FTAIL"                         // FFD9 后 ftyp box 兜底
}

/** 焦段分档（方案书 §16.7）：<16 超广 / 16–24 广角 / 24–35 标准 / 35–70 中焦 / 70–200 长焦 / >200 超长焦 / 未知 */
object FocalBands {
    const val ULTRA_WIDE = "ULTRA_WIDE"
    const val WIDE = "WIDE"
    const val STANDARD = "STANDARD"
    const val MID_TELE = "MID_TELE"
    const val TELE = "TELE"
    const val SUPER_TELE = "SUPER_TELE"
    const val UNKNOWN = "UNKNOWN"

    val ordered = listOf(
        ULTRA_WIDE, WIDE, STANDARD, MID_TELE, TELE, SUPER_TELE, UNKNOWN
    )

    val labels = mapOf(
        ULTRA_WIDE to "超广", WIDE to "广角", STANDARD to "标准",
        MID_TELE to "中焦", TELE to "长焦", SUPER_TELE to "超长焦", UNKNOWN to "未知"
    )

    /** 分档规则：[16,24) WIDE · [24,35) STANDARD · [35,70) MID_TELE · [70,200] TELE */
    fun of(focalLen35mm: Int?): String = when {
        focalLen35mm == null -> UNKNOWN
        focalLen35mm < 16 -> ULTRA_WIDE
        focalLen35mm < 24 -> WIDE
        focalLen35mm < 35 -> STANDARD
        focalLen35mm < 70 -> MID_TELE
        focalLen35mm <= 200 -> TELE
        else -> SUPER_TELE
    }
}

/** 大小筛选规则操作符 */
object SizeOps {
    const val GE = "GE"           // 大于等于（UI 文案「大于」按 ≥ 语义处理）
    const val LE = "LE"           // 小于等于
    const val BETWEEN = "BETWEEN" // 介于（开区间两端含）
}
