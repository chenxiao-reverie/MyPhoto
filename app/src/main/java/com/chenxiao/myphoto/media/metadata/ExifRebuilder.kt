package com.chenxiao.myphoto.media.metadata

import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * ExifRebuilder（方案书 §16.9，M7-T2）：EXIF APP1 白名单重建器。
 *
 * 读取原文件 EXIF 白名单字段（androidx.exifinterface）→ 按规范重建 TIFF APP1：
 * - 字节序小端（II）、Magic 42、IFD0 @8 → ExifIFD 链（0x8769）；
 * - IFD0：Make / Model / LensModel / DateTime / Orientation / PixelX·YDimension / ColorSpace；
 * - ExifIFD：DateTimeOriginal(+SubSecTimeOriginal) / ExposureTime / FNumber / ISOSpeedRatings /
 *   FocalLength / FocalLengthIn35mmFilm / WhiteBalance / Flash / ExposureBiasValue；
 * - GPS IFD 按 [RebuildOptions.keepGps]（默认关，恒去——本重建器不从原文件提取 GPS 字节）；
 * - IFD1 缩略图按 [RebuildOptions.keepThumbnail]（默认关，恒去——AndroidX API 不暴露原缩略图字节，
 *   方案书偏差记 §9.3 M7）；
 * - 恒去除：MakerNotes(0x927C)、Software/Artist/Owner 等非拍摄字段。
 *
 * 输出 = 完整 APP1 载荷（"Exif\0\0" + TIFF），不含 marker 与长度字段（由 JpegSegmentRewriter 重算）。
 */
object ExifRebuilder {

    data class ExifFields(
        val make: String?,
        val model: String?,
        val lensModel: String?,
        val dateTime: String?,           // IFD0 DateTime（文件级）
        val dateTimeOriginal: String?,   // ExifIFD 0x9003
        val subSecTimeOriginal: String?, // ExifIFD 0x9291（注意 0x9292 是 SubSecTimeDigitized）
        val exposureTime: String?,       // "1/125"
        val fNumber: String?,            // "f/1.8" → RATIONAL 18/10
        val iso: Int?,
        val focalLength: String?,        // "8.7/1"
        val focalLength35mm: Int?,
        val whiteBalance: Int?,          // 0=自动 1=手动
        val flash: Int?,
        val exposureBias: String?,       // "-1/1"
        val orientation: Int?,           // 1..8
        val pixelX: Int?,
        val pixelY: Int?,
        val colorSpace: Int?             // 1=sRGB
    )

    data class RebuildOptions(
        val keepGps: Boolean = false,
        val keepThumbnail: Boolean = false
    )

    /** 读白名单字段；无 EXIF 或全空 → null（调用方降级为「删除整个 EXIF APP1」） */
    fun readFields(file: File): ExifFields? {
        return try {
            val exif = ExifInterface(file.absolutePath)
            // 注意：Orientation 不参与「有无 EXIF」判定——AndroidX 对无 EXIF 文件也会返回内置默认
            // Orientation="0"（getAttributeInt 得 0），会误判为「有 EXIF」导致全空字段重建。
            val hasAny = listOfNotNull(
                exif.getAttribute(ExifInterface.TAG_MAKE),
                exif.getAttribute(ExifInterface.TAG_MODEL),
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME),
                exif.getAttribute(ExifInterface.TAG_F_NUMBER),
                exif.getAttribute(ExifInterface.TAG_DATETIME)
            ).any { it.isNotEmpty() }
            if (!hasAny) return null
            ExifFields(
            make = clean(exif.getAttribute(ExifInterface.TAG_MAKE)),
            model = clean(exif.getAttribute(ExifInterface.TAG_MODEL)),
            lensModel = clean(exif.getAttribute(ExifInterface.TAG_LENS_MODEL)),
            dateTime = clean(exif.getAttribute(ExifInterface.TAG_DATETIME)),
            dateTimeOriginal = clean(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
            subSecTimeOriginal = clean(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)),
            exposureTime = clean(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)),
            fNumber = clean(exif.getAttribute(ExifInterface.TAG_F_NUMBER)),
            iso = exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE },
            focalLength = clean(exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)),
            focalLength35mm = exif.getAttributeInt(
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, Int.MIN_VALUE
            ).takeIf { it != Int.MIN_VALUE },
            whiteBalance = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE },
            flash = exif.getAttributeInt(ExifInterface.TAG_FLASH, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE },
            exposureBias = clean(exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)),
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
                .takeIf { it in 1..8 },
            pixelX = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE },
            pixelY = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE },
            colorSpace = exif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, Int.MIN_VALUE)
                .takeIf { it != Int.MIN_VALUE }
        )
        } catch (_: IOException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * 重建 TIFF APP1 载荷（含 "Exif\0\0" 前缀）。
     * @return null = 无任何白名单字段（无需重建，调用方应删除 EXIF APP1）
     */
    fun rebuild(fields: ExifFields, options: RebuildOptions = RebuildOptions()): ByteArray? {
        val ifd0 = ArrayList<Tag>(6)
        val exif = ArrayList<Tag>(10)

        // IFD0（tag 升序写入，无需预先排序——buildIfd 内排序）
        // 注意：0xA001/0xA002/0xA003/0xA434 按 EXIF 规范属于 ExifIFD（非 IFD0），
        // 写入 IFD0 会被 AndroidX 读 IFD0 时忽略（已知 tag 集合不含它们）。
        fields.make?.let { ifd0 += Tag(0x010F, TYPE_ASCII, ascii(it)) }
        fields.model?.let { ifd0 += Tag(0x0110, TYPE_ASCII, ascii(it)) }
        fields.orientation?.let { ifd0 += Tag(0x0112, TYPE_SHORT, short(it)) }
        fields.dateTime?.let { ifd0 += Tag(0x0132, TYPE_ASCII, ascii(it)) }

        // ExifIFD
        fields.exposureTime?.let { exif += Tag(0x829A, TYPE_RATIONAL, rational(it)) }
        fields.fNumber?.let { exif += Tag(0x829D, TYPE_RATIONAL, rational(it)) }
        fields.dateTimeOriginal?.let { exif += Tag(0x9003, TYPE_ASCII, ascii(it)) }
        fields.exposureBias?.let { exif += Tag(0x9204, TYPE_SRATIONAL, rational(it)) }
        fields.focalLength?.let { exif += Tag(0x920A, TYPE_RATIONAL, rational(it)) }
        fields.flash?.let { exif += Tag(0x9209, TYPE_SHORT, short(it)) }
        fields.subSecTimeOriginal?.let { exif += Tag(0x9291, TYPE_ASCII, ascii(it)) }
        fields.iso?.let { exif += Tag(0x8827, TYPE_SHORT, short(it)) }
        fields.focalLength35mm?.let { exif += Tag(0xA405, TYPE_SHORT, short(it)) }
        fields.whiteBalance?.let { exif += Tag(0xA403, TYPE_SHORT, short(it)) }
        fields.colorSpace?.let { exif += Tag(0xA001, TYPE_SHORT, short(it)) }
        fields.pixelX?.let { exif += Tag(0xA002, TYPE_LONG, long(it)) }
        fields.pixelY?.let { exif += Tag(0xA003, TYPE_LONG, long(it)) }
        fields.lensModel?.let { exif += Tag(0xA434, TYPE_ASCII, ascii(it)) }

        if (ifd0.isEmpty() && exif.isEmpty()) return null

        return EXIF_HEADER + buildTiff(ifd0, exif)
    }

    // ---------------------------------------------------------------- TIFF 构建

    private data class Tag(val tag: Int, val type: Int, val value: ByteArray) {
        /** 条目计数（RATIONAL/SRATIONAL 每条 8 字节，其余按类型宽度） */
        val count: Int get() = when (type) {
            TYPE_RATIONAL, TYPE_SRATIONAL -> value.size / 8
            else -> value.size / typeSize(type)
        }
    }

    /**
     * 布局（全小端）：
     * [0..8)    header：II 2A00 0800 0000
     * [8..)     IFD0（count + entries + ExifIFD 指针条目 + next=0）
     * [..)      ExifIFD（若非空）
     * [..)      值区（>4 字节的条目值，按 IFD0→ExifIFD 顺序排）
     * IFD0 内 ExifIFD 指针条目（0x8769）= ExifIFD 起始偏移。
     *
     * 注意：IFD0 大小必须按「含 ExifIFD 指针条目」计算（多 1 条 = 12 字节），
     * 否则 ExifIFD 实际位置与指针/值区偏移全部错位（AndroidX 重读外存区字段得乱码）。
     */
    private fun buildTiff(ifd0: List<Tag>, exifIfd: List<Tag>): ByteArray {
        val headerSize = 8
        val hasExif = exifIfd.isNotEmpty()
        val ifd0EntryCount = ifd0.size + (if (hasExif) 1 else 0)
        val ifd0Size = 2 + ifd0EntryCount * 12 + 4
        val exifSize = if (hasExif) 2 + exifIfd.size * 12 + 4 else 0
        val exifOffset = headerSize + ifd0Size
        val valuesBase = exifOffset + exifSize

        // 值区：先为 IFD0 与 ExifIFD 中 >4 字节的条目按序分配偏移
        val all = ifd0 + exifIfd
        val offsets = HashMap<Tag, Int>()
        var cursor = valuesBase
        all.forEach { t ->
            if (t.value.size > 4) {
                offsets[t] = cursor
                cursor += t.value.size
            }
        }

        val out = ByteArrayOutputStream(cursor)
        // header
        out.write('I'.code); out.write('I'.code)
        out.write(0x2A); out.write(0)
        out.writeInt(headerSize)          // IFD0 @8
        // IFD0（+ ExifIFD 指针；type=LONG 与 AndroidX 自写一致，type=IFD(13) 会被部分读取器忽略）
        val ifd0All = ifd0.toMutableList()
        if (hasExif) ifd0All += Tag(0x8769, TYPE_LONG, intBytes(exifOffset))
        writeIfd(out, ifd0All, offsets)
        // ExifIFD
        if (hasExif) writeIfd(out, exifIfd, offsets)
        // 值区
        all.forEach { t -> if (t.value.size > 4) out.write(t.value) }
        return out.toByteArray()
    }

    private fun writeIfd(out: ByteArrayOutputStream, tags: List<Tag>, offsets: HashMap<Tag, Int>) {
        val sorted = tags.sortedBy { it.tag }
        out.writeShort(sorted.size)
        sorted.forEach { t ->
            out.writeShort(t.tag)
            out.writeShort(t.type)
            out.writeInt(t.count)
            if (t.value.size > 4) {
                out.writeInt(offsets[t] ?: 0)
            } else {
                out.write(t.value)
                repeat(4 - t.value.size) { out.write(0) }
            }
        }
        out.writeInt(0)   // next IFD = 0（无 IFD1 缩略图）
    }

    // ---------------------------------------------------------------- 类型与编码

    private const val TYPE_ASCII = 2
    private const val TYPE_SHORT = 3
    private const val TYPE_LONG = 4
    private const val TYPE_RATIONAL = 5
    private const val TYPE_SRATIONAL = 10

    private fun typeSize(type: Int): Int = when (type) {
        TYPE_SHORT -> 2
        TYPE_LONG -> 4
        TYPE_RATIONAL, TYPE_SRATIONAL -> 8
        else -> 1   // ASCII/UNDEFINED 等
    }

    private fun shortBytes(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte())
    /** LONG 值/偏移：4 字节小端（count=1） */
    private fun intBytes(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(),
        (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte()
    )
    private fun short(v: Int) = shortBytes(v.coerceIn(0, 0xFFFF))
    /** LONG（TYPE_LONG）：4 字节小端，count=1 */
    private fun long(v: Int) = intBytes(v)
    private fun ascii(s: String) = (s + '\u0000').toByteArray(Charsets.US_ASCII)

    /**
     * 有理数编码："1/125" → 8 字节（分子 4LE + 分母 4LE，count=1）；"f/1.8" 先去 f/ 前缀；
     * 小数（AndroidX 把 RATIONAL 字段 Double 字符串化后的形态，如 "0.016666666666666666"）
     * → BigDecimal 级精确十进制展开转分数并约分（误差 < 1e-17，AndroidX 重读 Double 显示与原值一致）；
     * 纯整数 "8" → "8/1"。
     */
    private fun rational(raw: String): ByteArray {
        val s = raw.trim().removePrefix("f/").removePrefix("F/")
        val slash = s.indexOf('/')
        val numPart = if (slash > 0) s.substring(0, slash).trim() else s
        val denPart = if (slash > 0) s.substring(slash + 1).trim() else "1"
        val (num, den) = decimalFraction(numPart, denPart)
        // RATIONAL/SRATIONAL 单条 = 分子 4LE + 分母 4LE（共 8 字节，count=1）
        return intBytes(num.toInt()) + intBytes(den.toInt())
    }

    /**
     * 两个十进制字符串 → 分数 (num, den)（已约分，且保证 |num|/|den| 在 Int 范围内——
     * EXIF RATIONAL/SRATIONAL 分子分母为 4 字节 LONG，超出会截断成错值）。
     * "1.8"/"1" → (9,5)；"0.016666666666666666"/"1" → 与 1/60 误差极小的分数；
     * 超长小数（AndroidX 对 RATIONAL 字段 Double 字符串化的形态）→ 降精度（分子分母同除 10 的幂，
     * 比值不变）到 Int 范围内再约分，AndroidX 重读 Double 显示与原值一致。
     */
    private fun decimalFraction(numStr: String, denStr: String): Pair<Long, Long> {
        val n = decimalToFraction(numStr)
        val d = decimalToFraction(denStr)
        // (n.num/n.den) / (d.num/d.den) = n.num*d.den / n.den*d.num
        var num = n.first * d.second
        var den = n.second * d.first
        if (den < 0) { num = -num; den = -den }
        if (den == 0L) { num = 0L; den = 1L }
        // Int 范围约束：分子分母同除以 10 的幂降精度（比值不变），再约分
        val limit = 0x7FFFFFFFL
        var scale = 1L
        while (Math.abs(num) / scale > limit || Math.abs(den) / scale > limit) scale *= 10
        if (scale > 1) {
            num = Math.round(num.toDouble() / scale)
            den = Math.round(den.toDouble() / scale)
            if (den == 0L) den = 1L
        }
        val g = gcd(Math.abs(num), Math.abs(den))
        return if (g > 0) (num / g) to (den / g) else num to den
    }

    /** "125"→(125,1)；"1.8"→(18,10)；"-0.3"→(-3,10)；非法 → (0,1) */
    private fun decimalToFraction(s: String): Pair<Long, Long> {
        if (s.isEmpty()) return 0L to 1L
        val neg = s.startsWith("-")
        val t = if (neg) s.substring(1) else s
        val dot = t.indexOf('.')
        val digits = t.filter { it.isDigit() }
        if (digits.isEmpty()) return 0L to 1L
        val num = (if (neg) "-" else "") + digits
        val den = if (dot >= 0) pow10(t.length - dot - 1) else 1L
        return (num.toLongOrNull() ?: 0L) to den
    }

    private fun pow10(n: Int): Long {
        var r = 1L
        repeat(n) { r *= 10 }
        return r
    }

    private fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

    private fun clean(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() }

    private val EXIF_HEADER = byteArrayOf(
        'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(),
        'f'.code.toByte(), 0, 0
    )

    private fun ByteArrayOutputStream.writeShort(v: Int) {
        write(v and 0xFF); write(v shr 8 and 0xFF)
    }

    private fun ByteArrayOutputStream.writeInt(v: Int) {
        write(v and 0xFF); write(v shr 8 and 0xFF); write(v shr 16 and 0xFF); write(v shr 24 and 0xFF)
    }

    /** 字段往返单测与 SanitizeVerifier 共用的字段值比对（AndroidX 读出的字符串形式） */
    fun fieldsForVerification(fields: ExifFields): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        fields.make?.let { m["Make"] = it }
        fields.model?.let { m["Model"] = it }
        fields.lensModel?.let { m["LensModel"] = it }
        fields.dateTimeOriginal?.let { m["DateTimeOriginal"] = it }
        fields.exposureTime?.let { m["ExposureTime"] = it }
        fields.fNumber?.let { m["FNumber"] = it }
        fields.iso?.let { m["ISO"] = it.toString() }
        fields.focalLength?.let { m["FocalLength"] = it }
        fields.focalLength35mm?.let { m["FocalLength35mm"] = it.toString() }
        fields.flash?.let { m["Flash"] = it.toString() }
        fields.orientation?.let { m["Orientation"] = it.toString() }
        return m
    }
}
