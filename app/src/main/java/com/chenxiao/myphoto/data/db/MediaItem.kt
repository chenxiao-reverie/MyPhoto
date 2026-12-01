package com.chenxiao.myphoto.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * media_items（方案书 §15 逐项照抄，不增不减字段）。
 * 索引 8 个：path UNIQUE、(category,sizeBytes)、(trashed,dateTaken)、ext、parentDir、
 * focalBand、cameraModel、dateTaken。
 */
@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["path"], unique = true),
        Index(value = ["category", "sizeBytes"]),
        Index(value = ["trashed", "dateTaken"]),
        Index(value = ["ext"]),
        Index(value = ["parentDir"]),
        Index(value = ["focalBand"]),
        Index(value = ["cameraModel"]),
        Index(value = ["dateTaken"])
    ]
)
data class MediaItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val parentDir: String,
    val fileName: String,
    val ext: String,
    val category: String,            // PHOTO | RAW | LIVE_PHOTO | VIDEO | OTHER
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val dateTaken: Long,
    val dateModified: Long,
    // live 图
    val isLive: Boolean = false,
    val liveVideoOffset: Long = 0,
    val liveVideoLength: Long = 0,
    val liveFormat: String? = null,  // GCAMERA_CONTAINER | MICROVIDEO | SEF | FTAIL
    // EXIF 统计字段（扫描期快提，失败留 null 不重试）
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLen35mm: Int? = null,
    val focalBand: String? = null,   // FocalBands.of(focalLen35mm)
    val aperture: Double? = null,
    val shutterSpeed: String? = null,
    val iso: Int? = null,
    // 回收站
    val trashed: Boolean = false,
    val trashedAt: Long? = null,
    val originalPath: String? = null
)

/** 扫描增量比对指纹（方案书 §16.1：dateModified + sizeBytes 比对） */
data class MediaItemFingerprint(
    val id: Long,
    val path: String,
    val dateModified: Long,
    val sizeBytes: Long,
    val trashed: Boolean
)
