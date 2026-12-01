package com.chenxiao.myphoto.data.db

/**
 * 内置 seed（方案书 §15）：一次建齐，onCreate 注入。
 *
 * 大小筛选组 seed：一刻相册超限（照片/RAW/live ≥35MB；视频 ≥100MB），pinned=true。
 * 发布压缩组 seed 5 个（数值来源证据链 #11，码率经验值 A9）。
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

    val compressTemplates: List<CompressTemplate> by lazy {
        listOf(
            CompressTemplate(
                name = "小红书",
                platform = Platforms.XHS,
                photoFormat = PhotoFormats.JPEG,
                jpegQuality = 85,
                targetWidth = 1080,
                targetHeight = 0,
                fitMode = FitModes.SCALE,
                targetSizeKb = 1500,
                videoWidth = 1080,
                videoHeight = 1920,
                videoBitrateMbps = 8,
                videoKeepAudio = true,
                isBuiltin = true,
                pinned = true,
                sortIndex = 0
            ),
            CompressTemplate(
                name = "抖音",
                platform = Platforms.DOUYIN,
                photoFormat = PhotoFormats.JPEG,
                jpegQuality = 85,
                targetWidth = 1080,
                targetHeight = 1920,
                fitMode = FitModes.SCALE,
                targetSizeKb = 0,
                videoWidth = 1080,
                videoHeight = 1920,
                videoBitrateMbps = 10,
                videoKeepAudio = true,
                isBuiltin = true,
                pinned = false,
                sortIndex = 1
            ),
            CompressTemplate(
                name = "微信朋友圈",
                platform = Platforms.WECHAT,
                photoFormat = PhotoFormats.JPEG,
                jpegQuality = 65,
                targetWidth = 1080,
                targetHeight = 1080,
                fitMode = FitModes.SCALE,
                targetSizeKb = 0,
                videoWidth = 1080,
                videoHeight = 0,
                videoBitrateMbps = 6,
                videoKeepAudio = true,
                isBuiltin = true,
                pinned = false,
                sortIndex = 2
            ),
            CompressTemplate(
                name = "微博",
                platform = Platforms.WEIBO,
                photoFormat = PhotoFormats.JPEG,
                jpegQuality = 85,
                targetWidth = 1080,
                targetHeight = 0,
                fitMode = FitModes.SCALE,
                targetSizeKb = 0,
                videoWidth = 1920,
                videoHeight = 1080,
                videoBitrateMbps = 8,
                videoKeepAudio = true,
                isBuiltin = true,
                pinned = false,
                sortIndex = 3
            ),
            CompressTemplate(
                name = "通用保画质",
                platform = Platforms.GENERAL,
                photoFormat = PhotoFormats.JPEG,
                jpegQuality = 88,
                targetWidth = 0,
                targetHeight = 0,
                fitMode = FitModes.SCALE,
                targetSizeKb = 0,
                videoWidth = 1920,
                videoHeight = 1080,
                videoBitrateMbps = 12,
                videoKeepAudio = true,
                isBuiltin = true,
                pinned = false,
                sortIndex = 4
            )
        )
    }
}
