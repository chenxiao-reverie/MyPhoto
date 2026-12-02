package com.chenxiao.myphoto.data.filter

import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.db.SizeRule
import kotlinx.serialization.Serializable

/**
 * 大小类别分段（P2 大小组「全部/照片/视频」）。
 * 照片 = PHOTO + RAW + LIVE_PHOTO（方案书 §15 模板规则同口径）。
 */
object SizeCats {
    const val ALL = "ALL"
    const val PHOTO = "PHOTO"
    const val VIDEO = "VIDEO"

    val labels = mapOf(ALL to "全部", PHOTO to "照片", VIDEO to "视频")
    val ordered = listOf(ALL, PHOTO, VIDEO)
}

/** P2 格式 chips（JPG / PNG / GIF / HEIC / RAW / 视频） */
object FormatChips {
    const val JPG = "JPG"
    const val PNG = "PNG"
    const val GIF = "GIF"
    const val HEIC = "HEIC"
    const val RAW = "RAW"
    const val VIDEO = "VIDEO"

    val ordered = listOf(JPG, PNG, GIF, HEIC, RAW, VIDEO)
}

/** P3 排序菜单：大小降序/升序/日期新→旧 */
object FilterSorts {
    const val SIZE_DESC = "SIZE_DESC"
    const val SIZE_ASC = "SIZE_ASC"
    const val DATE_DESC = "DATE_DESC"

    val labels = mapOf(
        SIZE_DESC to "大小 降序", SIZE_ASC to "大小 升序", DATE_DESC to "日期 新→旧"
    )
    val ordered = listOf(SIZE_DESC, SIZE_ASC, DATE_DESC)
}

/**
 * 筛选条件（P2 面板状态，跨页面传递用 kotlinx-serialization 编码进导航参数）。
 * 各组之间 AND；模板规则组、格式组、焦段组内部 OR。
 */
@Serializable
data class FilterSpec(
    val templateId: Long? = null,     // 选中模板（null = 未选）
    val sizeCat: String = SizeCats.ALL,
    val sizeOp: String? = null,       // null = 未启用自定义大小；GE/LE/BETWEEN
    val sizeMinMb: Long = 0,
    val sizeMaxMb: Long = 0,
    val formats: List<String> = emptyList(),
    val dateStartMs: Long? = null,
    val dateEndMs: Long? = null,
    val focalBands: List<String> = emptyList(),
    // ---- M5-T3 统计下钻（P6 → P3 预置筛选；不进 P2 面板，仅由图表点击产生）----
    val categories: List<String> = emptyList(),
    val parentDirs: List<String> = emptyList(),
    val cameraRefs: List<CameraRef> = emptyList()
)

/**
 * 筛选 SQL 构建器（方案书 §16.4：查询走 Room RawQuery，不动表结构）。
 * 全部子句字符串为常量拼接，数值一律绑定参数，无注入面。
 */
object FilterQueryBuilder {

    const val MB = 1024L * 1024L

    data class Built(val whereSql: String, val args: List<Any>) {
        /** whereSql 不含 WHERE 关键字，恒以 trashed = 0 开头 */
        val isEmpty get() = whereSql == "trashed = 0"
    }

    /** @param rules 已选模板解码后的规则（templateId 非空时必传，可为空列表） */
    fun build(spec: FilterSpec, rules: List<SizeRule>?): Built {
        val clauses = mutableListOf("trashed = 0")
        val args = mutableListOf<Any>()

        // ---- 模板规则组（内部 OR）----
        if (spec.templateId != null && rules != null && rules.isNotEmpty()) {
            val parts = rules.joinToString(" OR ") { rule ->
                when (rule.op) {
                    SizeOps.BETWEEN ->
                        "(category = ? AND sizeBytes BETWEEN ? AND ?)".also {
                            args.add(rule.category); args.add(rule.minMb * MB); args.add(rule.maxMb * MB)
                        }
                    SizeOps.LE ->
                        "(category = ? AND sizeBytes <= ?)".also {
                            args.add(rule.category); args.add(rule.minMb * MB)
                        }
                    else ->
                        "(category = ? AND sizeBytes >= ?)".also {
                            args.add(rule.category); args.add(rule.minMb * MB)
                        }
                }
            }
            clauses.add("($parts)")
        }

        // ---- 自定义大小 ----
        if (spec.sizeOp != null && spec.sizeMinMb > 0) {
            val catClause = when (spec.sizeCat) {
                SizeCats.PHOTO -> "category IN (?, ?, ?)".also {
                    args.add(Categories.PHOTO); args.add(Categories.RAW); args.add(Categories.LIVE_PHOTO)
                }
                SizeCats.VIDEO -> "category = ?".also { args.add(Categories.VIDEO) }
                else -> null
            }
            val sizeClause = when (spec.sizeOp) {
                SizeOps.BETWEEN -> {
                    if (spec.sizeMaxMb > spec.sizeMinMb) {
                        "sizeBytes BETWEEN ? AND ?".also {
                            args.add(spec.sizeMinMb * MB); args.add(spec.sizeMaxMb * MB)
                        }
                    } else null
                }
                SizeOps.LE -> "sizeBytes <= ?".also { args.add(spec.sizeMinMb * MB) }
                else -> "sizeBytes >= ?".also { args.add(spec.sizeMinMb * MB) }
            }
            if (sizeClause != null) {
                if (catClause != null) clauses.add("($catClause AND $sizeClause)") else clauses.add(sizeClause)
            }
        }

        // ---- 格式组（内部 OR）----
        if (spec.formats.isNotEmpty()) {
            val parts = mutableListOf<String>()
            spec.formats.forEach { chip ->
                when (chip) {
                    FormatChips.JPG -> "ext IN (?, ?)".also { args.add("jpg"); args.add("jpeg") }
                    FormatChips.PNG -> "ext = ?".also { args.add("png") }
                    FormatChips.GIF -> "ext = ?".also { args.add("gif") }
                    FormatChips.HEIC -> "ext IN (?, ?)".also { args.add("heic"); args.add("heif") }
                    FormatChips.RAW -> "category = ?".also { args.add(Categories.RAW) }
                    FormatChips.VIDEO -> "category = ?".also { args.add(Categories.VIDEO) }
                    else -> null
                }?.let { parts.add(it) }
            }
            if (parts.isNotEmpty()) clauses.add("(${parts.joinToString(" OR ")})")
        }

        // ---- 日期 ----
        if (spec.dateStartMs != null) {
            clauses.add("dateTaken >= ?")
            args.add(spec.dateStartMs)
        }
        if (spec.dateEndMs != null) {
            clauses.add("dateTaken <= ?")
            args.add(spec.dateEndMs)
        }

        // ---- 焦段组（内部 OR）----
        // UNKNOWN 在库里既可能是 NULL 也可能是空串（扫描期快提失败），必须显式覆盖，
        // 否则 P6「未知柱」下钻会得到 0 项（M5-T3）。
        if (spec.focalBands.isNotEmpty()) {
            val known = spec.focalBands.filter { it != FocalBands.UNKNOWN }
            val parts = mutableListOf<String>()
            if (known.isNotEmpty()) {
                parts.add("focalBand IN (${known.joinToString(", ") { "?" }})")
                args.addAll(known)
            }
            if (FocalBands.UNKNOWN in spec.focalBands) {
                parts.add("(focalBand IS NULL OR focalBand = '' OR focalBand = 'UNKNOWN')")
            }
            if (parts.isNotEmpty()) clauses.add("(${parts.joinToString(" OR ")})")
        }

        // ---- M5-T3 统计下钻组：类别 / 文件夹 / 机型（组内 OR，组间 AND）----
        if (spec.categories.isNotEmpty()) {
            clauses.add("category IN (${spec.categories.joinToString(", ") { "?" }})")
            args.addAll(spec.categories)
        }
        if (spec.parentDirs.isNotEmpty()) {
            clauses.add("parentDir IN (${spec.parentDirs.joinToString(", ") { "?" }})")
            args.addAll(spec.parentDirs)
        }
        if (spec.cameraRefs.isNotEmpty()) {
            // 与 StatsDao 的 COALESCE(cameraMake,'') / COALESCE(cameraModel,'') 分组口径一致
            val parts = spec.cameraRefs.map { ref ->
                "(COALESCE(cameraMake, '') = ? AND COALESCE(cameraModel, '') = ?)".also {
                    args.add(ref.make)
                    args.add(ref.model)
                }
            }
            clauses.add("(${parts.joinToString(" OR ")})")
        }

        return Built(clauses.joinToString(" AND "), args)
    }

    /** 排序子句（P3 排序菜单；结果页默认按大小降序） */
    fun orderBy(sort: String): String = when (sort) {
        FilterSorts.SIZE_ASC -> "sizeBytes ASC, id ASC"
        FilterSorts.DATE_DESC -> "dateTaken DESC, id DESC"
        else -> "sizeBytes DESC, id DESC"
    }

    /** 「条件非空」= 顶栏 tune 激活点（P2 关闭后条件保留） */
    fun isActive(spec: FilterSpec): Boolean =
        spec.templateId != null ||
            (spec.sizeOp != null && spec.sizeMinMb > 0) ||
            spec.formats.isNotEmpty() ||
            spec.dateStartMs != null || spec.dateEndMs != null ||
            spec.focalBands.isNotEmpty() || spec.categories.isNotEmpty() ||
            spec.parentDirs.isNotEmpty() || spec.cameraRefs.isNotEmpty()

    /**
     * 结果行「超限」判定（P3：超限项大小 danger 加粗）——
     * 命中任一 GE 语义规则（模板 GE 或自定义 GE），且类别匹配。
     */
    fun isOversized(item: MediaItem, spec: FilterSpec, rules: List<SizeRule>?): Boolean {
        rules?.forEach { rule ->
            if (rule.op != SizeOps.LE && rule.category == item.category &&
                item.sizeBytes >= rule.minMb * MB
            ) return true
        }
        if (spec.sizeOp == SizeOps.GE && spec.sizeMinMb > 0 && item.sizeBytes >= spec.sizeMinMb * MB) {
            val catMatch = when (spec.sizeCat) {
                SizeCats.PHOTO -> item.category in listOf(
                    Categories.PHOTO, Categories.RAW, Categories.LIVE_PHOTO
                )
                SizeCats.VIDEO -> item.category == Categories.VIDEO
                else -> true
            }
            if (catMatch) return true
        }
        return false
    }
}

/** P2 焦段 chips 文案（顺序枚举见 FocalBands.ordered） */
val FOCAL_CHIP_LABELS = mapOf(
    FocalBands.ULTRA_WIDE to "超广", FocalBands.WIDE to "广角", FocalBands.STANDARD to "标准",
    FocalBands.MID_TELE to "中焦", FocalBands.TELE to "长焦", FocalBands.SUPER_TELE to "超长焦"
)
