package com.chenxiao.myphoto.data.scanner

import com.chenxiao.myphoto.data.db.Categories

/**
 * 扩展名白名单 + category 判定（方案书 §16.2，白名单可编辑——M7 设置页）。
 * 白名单外文件不入库（任务书 M1-T4 DoD）。
 */
object FileClassifier {

    /** 默认扫描目录（方案书 §16.1，M7 可编辑） */
    val defaultScanDirs: List<String> = listOf(
        "/storage/emulated/0/DCIM",
        "/storage/emulated/0/Pictures",
        "/storage/emulated/0/Download"
    )

    private val photoExts = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp")
    private val rawExts = setOf("dng", "arw", "srw")
    private val videoExts = setOf("mp4", "mov", "mkv", "3gp", "webm")

    /** live 检测只对这些扩展做（方案书 §16.3：小米 live = JPEG 尾嵌 MP4；HEIC live 存在同样处理） */
    val liveDetectExts = setOf("jpg", "jpeg", "heic", "heif")

    /** EXIF 快提只对这些扩展做（JPEG/HEIC/RAW，方案书 §16.1） */
    val exifExts = setOf("jpg", "jpeg", "heic", "heif", "bmp") + rawExts

    fun extOf(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase()

    /** 白名单判定：null = 不入库 */
    fun categoryOf(ext: String): String? = when {
        ext in photoExts -> Categories.PHOTO
        ext in rawExts -> Categories.RAW
        ext in videoExts -> Categories.VIDEO
        else -> null
    }

    /** 扫描时排除的目录：应用自身回收站、Android 数据区、缩略图缓存、隐藏目录 */
    fun isExcludedDir(dirName: String, path: String): Boolean =
        dirName.startsWith(".") ||
            path.startsWith("/storage/emulated/0/Android") ||
            dirName.equals(".thumbnails", ignoreCase = true)
}
