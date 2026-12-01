package com.chenxiao.myphoto.data.template

import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeTemplate

/**
 * P4b 规则编辑器草稿模型（UI 规格 §4.P4b）。
 * 一行规则 = 类别多选 + 操作符 + 数值；落库时按类别展开为多条 SizeRule（一条规则一个类别，方案书 §15）。
 * 纯 Kotlin 无 Android 依赖，便于单测覆盖展开/合并/校验。
 */
data class RuleDraft(
    val categories: Set<String> = emptySet(),
    val op: String = SizeOps.GE,
    val minMb: Long = 0,
    val maxMb: Long = 0
)

data class TemplateDraft(
    val name: String = "",
    val pinned: Boolean = false,
    val rules: List<RuleDraft> = listOf(RuleDraft())
)

/** 一行校验错误（null = 通过） */
data class TemplateValidation(
    val nameError: String? = null,
    val ruleErrors: List<String?> = emptyList()
) {
    val isValid: Boolean get() = nameError == null && ruleErrors.all { it == null }
}

object TemplateDraftCodec {

    /** P4b 类别多选 chips 顺序：照片 / RAW / live 图 / 视频 */
    val editableCategories = listOf(
        com.chenxiao.myphoto.data.db.Categories.PHOTO,
        com.chenxiao.myphoto.data.db.Categories.RAW,
        com.chenxiao.myphoto.data.db.Categories.LIVE_PHOTO,
        com.chenxiao.myphoto.data.db.Categories.VIDEO
    )

    val categoryLabels = mapOf(
        com.chenxiao.myphoto.data.db.Categories.PHOTO to "照片",
        com.chenxiao.myphoto.data.db.Categories.RAW to "RAW",
        com.chenxiao.myphoto.data.db.Categories.LIVE_PHOTO to "live 图",
        com.chenxiao.myphoto.data.db.Categories.VIDEO to "视频"
    )

    /** 编辑器下拉顺序：大于 / 小于 / 介于 */
    val opChoices = listOf(SizeOps.GE, SizeOps.LE, SizeOps.BETWEEN)
    val opLabels = mapOf(SizeOps.GE to "大于", SizeOps.LE to "小于", SizeOps.BETWEEN to "介于")

    /** 库 → 草稿：同 (op, min, max) 的规则合并为一行多类别 */
    fun fromRules(name: String, pinned: Boolean, rules: List<SizeRule>): TemplateDraft {
        val grouped: List<Pair<Triple<String, Long, Long>, Set<String>>> =
            LinkedHashMap<Triple<String, Long, Long>, MutableSet<String>>().apply {
                rules.forEach { r ->
                    getOrPut(Triple(r.op, r.minMb, r.maxMb)) { linkedSetOf() }.add(r.category)
                }
            }.entries.map { it.key to it.value }
        val drafts = grouped.ifEmpty {
            listOf(Triple(SizeOps.GE, 0L, 0L) to emptySet<String>())
        }.map { (key, cats) ->
            RuleDraft(categories = cats, op = key.first, minMb = key.second, maxMb = key.third)
        }
        return TemplateDraft(name = name, pinned = pinned, rules = drafts)
    }

    fun fromTemplate(template: SizeTemplate): TemplateDraft =
        fromRules(template.name, template.pinned, com.chenxiao.myphoto.data.db.SizeRulesCodec.decode(template.rulesJson))

    /** 草稿 → 库：每行按类别展开（BETWEEN 的 max 原样携带；非 BETWEEN 时 max 归 0） */
    fun toRules(draft: TemplateDraft): List<SizeRule> = draft.rules.flatMap { row ->
        row.categories.map { cat ->
            SizeRule(
                category = cat,
                op = row.op,
                minMb = row.minMb,
                maxMb = if (row.op == SizeOps.BETWEEN) row.maxMb else 0L
            )
        }
    }

    /** 校验（UI 规格 P4b §6：行内红字，不弹窗） */
    fun validate(draft: TemplateDraft): TemplateValidation {
        val nameError = if (draft.name.isBlank()) "请输入模板名称" else null
        val ruleErrors = draft.rules.map { row ->
            when {
                row.categories.isEmpty() -> "至少选择一个类别"
                row.minMb <= 0 -> "请输入大于 0 的数值"
                row.op == SizeOps.BETWEEN && row.maxMb <= row.minMb -> "上限需大于下限"
                else -> null
            }
        }
        return TemplateValidation(nameError, ruleErrors)
    }
}
