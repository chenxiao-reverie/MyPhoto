package com.chenxiao.myphoto.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * size_templates（方案书 §15）。rulesJson = List<SizeRule> 的 JSON。
 */
@Entity(tableName = "size_templates")
data class SizeTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val rulesJson: String,
    val isBuiltin: Boolean = false,
    val pinned: Boolean = false,
    val sortIndex: Int = 0
)

/** 一条大小筛选规则：某类别 + 操作符 + MB 数值区间。 */
@Serializable
data class SizeRule(
    val category: String,    // Categories.xxx（一条规则一个类别）
    val op: String,          // SizeOps.GE / LE / BETWEEN
    val minMb: Long,         // GE/LE 用 minMb；BETWEEN 用 [minMb, maxMb]
    val maxMb: Long = 0
)

/** rulesJson 序列化编解码（kotlinx-serialization，任务书 §3.1 白名单） */
object SizeRulesCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(rules: List<SizeRule>): String = json.encodeToString(rules)

    fun decode(rulesJson: String): List<SizeRule> = json.decodeFromString(rulesJson)
}

/** 模板规则摘要（P4 卡片 t.meta 文案） */
fun SizeTemplate.rulesSummary(): String =
    SizeRulesCodec.decode(rulesJson).joinToString(" ／ ") { rule ->
        val cat = when (rule.category) {
            Categories.PHOTO -> "照片"
            Categories.RAW -> "RAW"
            Categories.LIVE_PHOTO -> "live图"
            Categories.VIDEO -> "视频"
            Categories.OTHER -> "其他"
            else -> rule.category
        }
        when (rule.op) {
            SizeOps.BETWEEN -> "$cat ${rule.minMb}–${rule.maxMb}MB"
            SizeOps.LE -> "$cat ≤${rule.minMb}MB"
            else -> "$cat ≥${rule.minMb}MB"
        }
    }
