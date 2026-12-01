package com.chenxiao.myphoto.media.exif

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * ExifReader（方案书 §16.7）：扫描期快提统计字段（只读头段，失败留 null 不重试）。
 * androidx.exifinterface 官方支持 JPEG/PNG/WebP/HEIC/DNG/ARW（证据链 7）。
 */
object ExifReader {

    /** 扫描期快提结果（9 个统计字段：3 机型 + 焦段 + 光圈快门 ISO + 方向 + 尺寸 + 拍摄时间） */
    data class ExifQuickInfo(
        val cameraMake: String?,
        val cameraModel: String?,
        val lensModel: String?,
        val focalLen35mm: Int?,
        val aperture: Double?,
        val shutterSpeed: String?,
        val iso: Int?,
        val orientation: Int,          // 1–8，5–8 需宽高对调
        val width: Int?,
        val height: Int?,
        val dateTakenEpochMs: Long?
    )

    private val exifDateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getDefault()
    }

    /** 读文件统计字段；异常/无 EXIF 返回 null 字段填充的 Info（不抛出，不重试）。 */
    fun readQuickInfo(file: File): ExifQuickInfo {
        return try {
            val exif = ExifInterface(file.absolutePath)
            ExifQuickInfo(
                cameraMake = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotEmpty() },
                cameraModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                lensModel = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                focalLen35mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
                aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, Double.MIN_VALUE)
                    .takeIf { it != Double.MIN_VALUE && it > 0 },
                shutterSpeed = formatShutter(
                    exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, Double.MIN_VALUE)
                        .takeIf { it != Double.MIN_VALUE && it > 0 }
                ),
                iso = exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
                width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
                height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
                dateTakenEpochMs = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?.let { parseExifDate(it) }
            )
        } catch (_: Exception) {
            // 失败静默（方案书 R6：失败留 null 不重试）
            ExifQuickInfo(
                null, null, null, null, null, null, null,
                ExifInterface.ORIENTATION_NORMAL, null, null, null
            )
        }
    }

    /** 快门速度格式化：1/100 · 1.3s · 2s */
    fun formatShutter(exposureSeconds: Double?): String? {
        if (exposureSeconds == null || exposureSeconds <= 0) return null
        return if (exposureSeconds < 0.5) {
            "1/${Math.round(1 / exposureSeconds)}"
        } else {
            val s = Math.round(exposureSeconds * 10) / 10.0
            if (s == Math.floor(s)) "${s.toInt()}s" else "${s}s"
        }
    }

    private fun parseExifDate(raw: String): Long? = try {
        exifDateFormat.parse(raw)?.time
    } catch (_: Exception) {
        null
    }

    /** 详情页拍摄时间格式化（M3 全量读取时复用） */
    fun formatTakenTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return fmt.format(Date(epochMs))
    }
}
