package com.chenxiao.myphoto.data.db

/**
 * 内置 seed（方案书 §15）：一次建齐，onCreate 注入。
 *
 * 大小筛选组 seed：一刻相册超限（照片/RAW/live ≥30MB；视频 ≥100MB），pinned=true。
 * （v1.6（2026-12-03 用户裁决）：照片阈值 35→30——「一刻相册的模板是照片大于 30MB」；
 *  RAW/live 随照片同口径降到 30，视频保持 100。UI 文案「大于」按 ≥ 语义处理（Enums.SizeOps.GE）。
 * （v1.5：发布压缩组 seed 随压缩功能整体移除，不再注入；compress_templates 表由
 * Migration(1,2) DROP，详见 MyPhotoDatabase。）
 */
object SeedData {

    const val OVERSIZE_TEMPLATE_NAME = "一刻相册超限"
    const val MB = 1024L * 1024L

    val sizeTemplates: List<SizeTemplate> by lazy {
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, minMb = 30),
            SizeRule(Categories.RAW, SizeOps.GE, minMb = 30),
            SizeRule(Categories.LIVE_PHOTO, SizeOps.GE, minMb = 30),
            SizeRule(Categories.VIDEO, SizeOps.GE, minMb = 100)
        )
        listOf(
            SizeTemplate(
                name = OVERSIZE_TEMPLATE_NAME,
                rulesJson = SizeRulesCodec.encode(rules),
                isBuiltin = true,
                pinned = true,
                sortIndex = 0
            )
        )
    }
}
