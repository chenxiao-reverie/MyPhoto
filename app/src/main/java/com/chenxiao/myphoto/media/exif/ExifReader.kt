package com.chenxiao.myphoto.media.exif

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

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

    // ---------------------------------------------------------------- M3-T5 全量读取（P5 EXIF 面板）

    /** P5 EXIF 面板数据（UI 规格 §5：拍摄参数组 / 文件信息组 / 位置组），缺项为 null → UI 显示「—」 */
    data class ExifFullInfo(
        // 拍摄参数组
        val make: String?,
        val model: String?,
        val lensModel: String?,
        val focalLengthMm: Double?,
        val focalLen35mm: Int?,
        val aperture: Double?,
        val shutterSpeed: String?,
        val iso: Int?,
        val exposureBias: Double?,
        val whiteBalance: String?,
        val flash: String?,
        val dateTimeOriginal: Long?,
        // 文件信息组
        val software: String?,
        val orientation: Int,
        val width: Int?,
        val height: Int?,
        // 位置组（D12 默认折叠）
        val latitude: Double?,
        val longitude: Double?,
        val altitude: Double?
    ) {
        /** 任一核心拍摄参数存在即视为「有 EXIF」，否则面板降级为仅文件信息 + 首行说明（UI 规格 §5） */
        val hasPhotoParams: Boolean
            get() = listOf(make, model, lensModel, focalLengthMm, aperture, shutterSpeed, iso, dateTimeOriginal)
                .any { it != null }

        companion object {
            val EMPTY = ExifFullInfo(
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, ExifInterface.ORIENTATION_NORMAL, null, null, null, null, null
            )
        }
    }

    /** 全量读取（IO 线程调用）：JPEG/HEIC/PNG/WebP/ARW/DNG 等 ExifInterface 可识别格式；失败返回 EMPTY */
    fun readFullExif(file: File): ExifFullInfo = try {
        val exif = ExifInterface(file.absolutePath)
        val latLong = exif.latLong
        ExifFullInfo(
            make = clean(exif.getAttribute(ExifInterface.TAG_MAKE)),
            model = clean(exif.getAttribute(ExifInterface.TAG_MODEL)),
            lensModel = clean(exif.getAttribute(ExifInterface.TAG_LENS_MODEL)),
            focalLengthMm = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { parseRational(it) },
            focalLen35mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE && it > 0 },
            aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, Double.MIN_VALUE)
                .takeIf { it != Double.MIN_VALUE && it > 0 },
            shutterSpeed = formatShutter(
                exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, Double.MIN_VALUE)
                    .takeIf { it != Double.MIN_VALUE && it > 0 }
            ),
            iso = exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE && it > 0 }
                ?: exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
            exposureBias = exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)?.let { parseRational(it) },
            whiteBalance = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE }?.let(::formatWhiteBalance),
            flash = exif.getAttributeInt(ExifInterface.TAG_FLASH, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE }?.let(::formatFlash),
            dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { parseExifDate(it) },
            software = clean(exif.getAttribute(ExifInterface.TAG_SOFTWARE)),
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
            width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE && it > 0 }
                ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
            height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE && it > 0 }
                ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, Int.MIN_VALUE)
                    .takeIf { it != Int.MIN_VALUE && it > 0 },
            latitude = latLong?.getOrNull(0),
            longitude = latLong?.getOrNull(1),
            altitude = exif.getAltitude(Double.NaN).takeUnless { it.isNaN() }
        )
    } catch (_: Exception) {
        // 失败静默（方案书 R6）；UI 按「无 EXIF」降级
        ExifFullInfo.EMPTY
    }

    /** 机型展示：Make + Model（"SONY" + "ILCE-7C" → "SONY ILCE-7C"）；小米 Make 多为 "Xiaomi" */
    fun formatCamera(make: String?, model: String?): String? = when {
        model == null -> make
        make == null -> model
        model.startsWith(make, ignoreCase = true) -> model
        else -> "$make $model"
    }

    /**
     * 焦距展示（UI 规格 §5）：手机 8.6mm（等效 23mm）；全画幅 A7C 实际=等效 → "41mm"。
     * 等效与实际相差 ≤1mm 视为同一值（全画幅），只显示一个。
     */
    fun formatFocal(mm: Double?, equivalent35: Int?): String? = when {
        mm == null && equivalent35 == null -> null
        equivalent35 == null -> formatMm(mm!!)
        mm == null -> "${equivalent35}mm"
        abs(equivalent35 - mm) <= 1.0 -> "${equivalent35}mm"
        else -> "${formatMm(mm)}（等效 ${equivalent35}mm）"
    }

    fun formatMm(mm: Double): String =
        if (mm >= 100) "${mm.roundToInt()}mm"
        else BigDecimal(mm).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "mm"

    /** 曝光补偿：+0.3 EV / -1 EV / 0 EV */
    fun formatExposureBias(ev: Double?): String? = ev?.let {
        val v = BigDecimal(it).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        if (it > 0) "+${v} EV" else "${v} EV"
    }

    fun formatWhiteBalance(code: Int): String? = when (code) {
        ExifInterface.WHITE_BALANCE_AUTO.toInt() -> "自动"
        ExifInterface.WHITE_BALANCE_MANUAL.toInt() -> "手动"
        else -> null
    }

    /**
     * 闪光灯：bit0 = 是否触发，bit4-5 = 模式（0 未知 / 1 强制 / 2 关闭 / 3 自动）。
     * 触发 → "开启"；未触发按模式 → "自动" / "关闭" / "强制闪光（未触发）"。
     */
    fun formatFlash(code: Int): String = when {
        code and 0x1 != 0 -> "开启"
        (code shr 4) and 0x3 == 3 -> "自动"
        (code shr 4) and 0x3 == 2 -> "关闭"
        (code shr 4) and 0x3 == 1 -> "强制闪光（未触发）"
        else -> "关闭"
    }

    fun formatGps(lat: Double, lon: Double): String {
        val latStr = String.format(Locale.US, "%.5f° %s", abs(lat), if (lat >= 0) "N" else "S")
        val lonStr = String.format(Locale.US, "%.5f° %s", abs(lon), if (lon >= 0) "E" else "W")
        return "$latStr, $lonStr"
    }

    fun formatAltitude(alt: Double): String = String.format(Locale.US, "海拔 %.1f m", alt)

    private fun clean(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() }

    private fun parseRational(raw: String): Double? {
        val parts = raw.trim().split('/')
        val num = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null
        val den = parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return num
        return if (den == 0.0) null else num / den
    }
}
