package com.chenxiao.myphoto.data.db

/**
 * 内置 seed（方案书 §15）：一次建齐，onCreate 注入。
 *
 * 大小筛选组 seed：一刻相册超限（照片/RAW/live ≥35MB；视频 ≥100MB），pinned=true。
 * （v1.5：发布压缩组 seed 随压缩功能整体移除，不再注入；compress_templates 表由
 * Migration(1,2) DROP，详见 MyPhotoDatabase。）
 */
object SeedData {

    const val OVERSIZE_TEMPLATE_NAME = "一刻相册超限"
    const val MB = 1024L * 1024L

    val sizeTemplates: List<SizeTemplate> by lazy {
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, minMb = 35),
            SizeRule(Categories.RAW, SizeOps.GE, minMb = 35),
            SizeRule(Categories.LIVE_PHOTO, SizeOps.GE, minMb = 35),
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
