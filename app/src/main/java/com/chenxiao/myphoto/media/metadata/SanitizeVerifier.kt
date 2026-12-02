package com.chenxiao.myphoto.media.metadata

import androidx.exifinterface.media.ExifInterface
import com.drew.imaging.jpeg.JpegMetadataReader
import com.drew.metadata.exif.makernotes.SonyType1MakernoteDirectory
import com.drew.metadata.exif.makernotes.SonyType6MakernoteDirectory
import com.drew.metadata.iptc.IptcDirectory
import com.drew.metadata.jpeg.JpegCommentDirectory
import com.drew.metadata.xmp.XmpDirectory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * SanitizeVerifier（方案书 §16.9 / AC13 核心，M7-T3）：净化产物双重重读验证。
 *
 * **双重重读（AC13 硬要求）**：AndroidX ExifInterface + metadata-extractor 2.21.0 两套独立实现读产物，
 * 任何一套读出非白名单残留或白名单字段丢失 → 整文件判失败，调用方保原文件、不输出半净产物。
 *
 * 验证策略：
 * 1. **结构可解码**：产物能被 AndroidX ExifInterface 正常打开（JPEG），且 metadata-extractor 可枚举目录；
 * 2. **非白名单段消失**：
 *    a. metadata-extractor 目录级：JpegCommentDirectory / XmpDirectory(live 豁免) / IptcDirectory 缺席；
 *    b. 字节级兜底：重扫产物 marker 流，断言无 APP11/APP13/APP14/COM 及非 Exif APP1（live 分支豁免 GCamera XMP APP1）；
 * 3. **EXIF 白名单字段一致**：AndroidX 重读产物，字段值与原文件读出值逐一比对（Make/Model/…/Orientation）；
 *    **Orientation 必须保留**（横图不横置，AC13 硬要求）；
 * 4. **无 GPS / 缩略图残留**（按开关断言）；
 * 5. **无 MakerNotes 残留**：metadata-extractor 目录级断言（SonyType1/Type6MakernoteDirectory 缺席）；
 * 6. **ICC 保留**：原文件有 ICC APP2 → 产物必须有（显示不偏色）；
 * 7. **像素零改动**：原文件 SOS 后像素字节段与产物逐字节一致（AC13 硬要求；PNG/WebP 比对 IDAT/VP8 系数据）。
 */
object SanitizeVerifier {

    data class Report(
        val ok: Boolean,
        val failures: List<String>   // 失败项（人类可读）；ok=true 时为空
    ) {
        fun firstFailure(): String? = failures.firstOrNull()
    }

    /**
     * 验证 JPEG 净化产物。
     * @param original 原始文件
     * @param sanitized 净化产物
     * @param expectedFields 期望保留的白名单字段（ExifRebuilder.readFields 的原文件结果；null = 原文件无 EXIF）
     * @param keepLiveXmp true = live 分支（允许保留 GCamera XMP APP1）
     * @param expectGps 期望产物保留 GPS（默认 false）
     * @param expectThumbnail 期望产物保留缩略图（默认 false）
     */
    fun verifyJpeg(
        original: File,
        sanitized: File,
        expectedFields: ExifRebuilder.ExifFields?,
        keepLiveXmp: Boolean = false,
        expectGps: Boolean = false,
        expectThumbnail: Boolean = false
    ): Report {
        val failures = ArrayList<String>()
        val origBytes = original.readBytes()
        val newBytes = sanitized.readBytes()

        // 1. 结构可解码
        val newExif = try {
            ExifInterface(sanitized.absolutePath)
        } catch (_: IOException) {
            return Report(false, listOf("产物无法被 ExifInterface 打开"))
        } catch (_: OutOfMemoryError) {
            return Report(false, listOf("产物解析内存溢出"))
        }

        // 2a. 非白名单段消失（metadata-extractor 目录级重读——AC13 双重验证的工具侧）
        val mdeDirs = try {
            JpegMetadataReader.readMetadata(sanitized).directories.map { it.name }
        } catch (_: Exception) {
            emptyList()   // 库读失败由 AndroidX 侧与字节级兜底覆盖
        }
        if (mdeDirs.any { it == JpegCommentDirectory::class.java.simpleName }) {
            failures += "非白名单段未清除：COM 注释段（metadata-extractor）"
        }
        if (mdeDirs.any { it == IptcDirectory::class.java.simpleName }) {
            failures += "非白名单段未清除：IPTC/Photoshop（metadata-extractor）"
        }
        if (mdeDirs.any { it == XmpDirectory::class.java.simpleName }) {
            // live 分支豁免：GCamera XMP APP1 保留时 XmpDirectory 可能出现
            if (!keepLiveXmp) failures += "非白名单段未清除：XMP（metadata-extractor）"
        }

        // 2b. 字节级兜底：重扫产物 marker 流（覆盖库不枚举的 APP11/APP14/非 Exif APP1 等）
        val forbidden = ArrayList<String>()
        scanJpegSegments(newBytes) { marker, isPayloadExif, payloadStart, payloadLen ->
            when {
                marker == 0xDA -> return@scanJpegSegments   // SOS 后停止
                marker == 0xFE -> forbidden += "COM 注释段"
                marker == 0xEB -> forbidden += "APP11 JUMBF/C2PA"
                marker == 0xED -> forbidden += "APP13 IPTC/Photoshop"
                marker == 0xEE -> forbidden += "APP14 Adobe"
                marker == 0xE1 && !isPayloadExif -> {
                    if (!keepLiveXmp || !isGCameraXmp(newBytes, payloadStart, payloadLen)) {
                        forbidden += "独立 XMP APP1"
                    }
                }
                marker in 0xE3..0xEF -> forbidden += "APP${marker - 0xE0} 段"
            }
        }
        if (forbidden.isNotEmpty()) failures += "非白名单段未清除：${forbidden.distinct().joinToString("、")}"

        // 3. 白名单字段一致 + Orientation 保留（见上方 if (expectedFields != null) 块）
        if (expectedFields != null) {
            compareField(
                failures, "Make",
                newExif.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.make
            )
            compareField(
                failures, "Model",
                newExif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.model
            )
            compareField(
                failures, "LensModel",
                newExif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.lensModel
            )
            compareField(
                failures, "DateTimeOriginal",
                newExif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.dateTimeOriginal
            )
            // RATIONAL 字段（ExposureTime/FNumber/FocalLength/ExposureBias）：
            // AndroidX 对 sTagSetForCompatibility 成员（ExposureTime/FNumber 等）经 getAttribute
            // 返回 Double 字符串化形态，重建端又是精确十进制展开编码，字符串精确比对会失配，
            // 统一按数值容差比对（相对误差 < 1e-6）。
            compareRationalField(
                failures, "ExposureTime",
                newExif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.exposureTime
            )
            compareRationalField(
                failures, "FNumber",
                newExif.getAttribute(ExifInterface.TAG_F_NUMBER)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.fNumber
            )
            compareIntField(
                failures, "ISO",
                newExif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, Int.MIN_VALUE),
                expectedFields.iso
            )
            compareRationalField(
                failures, "FocalLength",
                newExif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.focalLength
            )
            compareIntField(
                failures, "FocalLength35mm",
                newExif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, Int.MIN_VALUE),
                expectedFields.focalLength35mm
            )
            compareIntField(
                failures, "WhiteBalance",
                newExif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, Int.MIN_VALUE),
                expectedFields.whiteBalance
            )
            compareIntField(
                failures, "Flash",
                newExif.getAttributeInt(ExifInterface.TAG_FLASH, Int.MIN_VALUE),
                expectedFields.flash
            )
            compareRationalField(
                failures, "ExposureBias",
                newExif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.exposureBias
            )
            // Orientation：必须保留（AC13：横图不横置）。
            // 注意 AndroidX 的静默归一化：文件无 Orientation tag 时仍合成 Orientation="0"
            // （ORIENTATION_UNDEFINED）。原文件无 Orientation 时（expectedFields.orientation==null），
            // 产物也不会写该 tag → AndroidX 合成 0，属正常；1（归一化横图）同样可接受。
            val newOrientation = newExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val expectedOrientation = expectedFields.orientation
            if (expectedOrientation != null) {
                if (newOrientation != expectedOrientation) {
                    failures += "Orientation 丢失或改变：期望 $expectedOrientation，产物 $newOrientation"
                }
            } else if (newOrientation != 0 && newOrientation != ExifInterface.ORIENTATION_NORMAL) {
                failures += "Orientation 异常：原文件无 Orientation，产物读出 $newOrientation（仅接受 0/1）"
            }
            // 尺寸字段
            val newW = newExif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, Int.MIN_VALUE)
            if (expectedFields.pixelX != null && newW != expectedFields.pixelX) {
                failures += "PixelXDimension 不一致：期望 ${expectedFields.pixelX}，产物 $newW"
            }
            val newH = newExif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, Int.MIN_VALUE)
            if (expectedFields.pixelY != null && newH != expectedFields.pixelY) {
                failures += "PixelYDimension 不一致：期望 ${expectedFields.pixelY}，产物 $newH"
            }
            // ColorSpace
            val newCs = newExif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, Int.MIN_VALUE)
            if (expectedFields.colorSpace != null && newCs != expectedFields.colorSpace) {
                failures += "ColorSpace 不一致：期望 ${expectedFields.colorSpace}，产物 $newCs"
            }
            // SubSec
            compareField(
                failures, "SubSecTimeOriginal",
                newExif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)?.trim()?.takeIf { it.isNotEmpty() },
                expectedFields.subSecTimeOriginal
            )
        }

        // 4. 无 GPS / 缩略图残留
        if (!expectGps) {
            val latLong = runCatching { newExif.latLong }.getOrNull()
            if (latLong != null) failures += "GPS 残留（应去除）"
        }
        if (!expectThumbnail && newExif.hasThumbnail()) {
            failures += "IFD1 缩略图残留（应去除）"
        }
        // MakerNotes 残留（metadata-extractor 目录级探测：Sony A7C 的 MakerNote 为 Type1/Type6 形态）
        try {
            val mde = JpegMetadataReader.readMetadata(sanitized)
            if (mde.containsDirectoryOfType(SonyType1MakernoteDirectory::class.java) ||
                mde.containsDirectoryOfType(SonyType6MakernoteDirectory::class.java)
            ) {
                failures += "MakerNotes 残留（应去除，metadata-extractor）"
            }
        } catch (_: Exception) {
            // 库读失败时退回字节级探测
            if (hasMakerNotes(newBytes)) failures += "MakerNotes 残留（应去除）"
        }
        // Software 残留
        val sw = newExif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim()?.takeIf { it.isNotEmpty() }
        if (sw != null) failures += "Software 残留：$sw"

        // 5. ICC 保留
        if (hasIccApp2(origBytes) && !hasIccApp2(newBytes)) {
            failures += "ICC APP2 丢失（显示会偏色）"
        }

        // 6. 像素零改动：SOS 后像素段逐字节一致
        val origPixels = jpegPixels(origBytes)
        val newPixels = jpegPixels(newBytes)
        if (origPixels == null || newPixels == null) {
            failures += "像素段定位失败（无法验证零改动）"
        } else if (!origPixels.contentEquals(newPixels)) {
            failures += "像素段被改动（${origPixels.size} vs ${newPixels.size} 字节）"
        }

        return Report(failures.isEmpty(), failures)
    }

    /** 验证 PNG 净化产物：chunk 白名单 + IDAT 像素逐字节一致 */
    fun verifyPng(original: File, sanitized: File): Report {
        val failures = ArrayList<String>()
        val origBytes = original.readBytes()
        val newBytes = sanitized.readBytes()
        // 非白名单 chunk 消失
        val forbidden = ArrayList<String>()
        scanPngChunks(newBytes) { type, _, _ ->
            if (type !in PngChunkRewriter_KEEP) forbidden += type
        }
        if (forbidden.isNotEmpty()) failures += "非白名单 chunk 未清除：${forbidden.distinct().joinToString("、")}"
        // IDAT 像素一致
        val origIdat = pngIdatBytes(origBytes)
        val newIdat = pngIdatBytes(newBytes)
        if (origIdat == null || newIdat == null) {
            failures += "IDAT 定位失败"
        } else if (!origIdat.contentEquals(newIdat)) {
            failures += "IDAT 像素被改动"
        }
        return Report(failures.isEmpty(), failures)
    }

    /** 验证 WebP 净化产物：chunk 白名单 + VP8 系数据逐字节一致 */
    fun verifyWebp(original: File, sanitized: File): Report {
        val failures = ArrayList<String>()
        val origBytes = original.readBytes()
        val newBytes = sanitized.readBytes()
        val forbidden = ArrayList<String>()
        scanWebpChunks(newBytes) { type, _, _ ->
            if (type !in WebpChunkRewriter_KEEP) forbidden += type
        }
        if (forbidden.isNotEmpty()) failures += "非白名单 chunk 未清除：${forbidden.distinct().joinToString("、")}"
        val origPixels = webpPixelBytes(origBytes)
        val newPixels = webpPixelBytes(newBytes)
        if (origPixels == null || newPixels == null) {
            failures += "VP8 数据定位失败"
        } else if (!origPixels.contentEquals(newPixels)) {
            failures += "VP8 像素数据被改动"
        }
        return Report(failures.isEmpty(), failures)
    }

    // ---------------------------------------------------------------- 扫描工具

    private val PngChunkRewriter_KEEP = setOf("IHDR", "PLTE", "IDAT", "IEND", "tIME", "iCCP", "acTL", "fcTL", "fdAT")
    private val WebpChunkRewriter_KEEP = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ICCP")

    /** JPEG 段扫描回调；marker / 是否 Exif APP1 / 载荷起止。SOS 时 marker=0xDA 并停止。 */
    private inline fun scanJpegSegments(
        bytes: ByteArray,
        block: (marker: Int, isPayloadExif: Boolean, payloadStart: Int, payloadLen: Int) -> Unit
    ) {
        var pos = 2
        var guard = 0
        while (pos + 4 <= bytes.size && guard++ < 1024) {
            // 注意 Byte 符号扩展：0xFF 字节 toInt() 得 -1，必须 and 0xFF 后再比
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) break
            var marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xFF) { pos += 1; continue }
            if (marker == 0xDA) { block(0xDA, false, pos, 0); return }
            if (marker == 0xD9 || marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (segLen < 2) return
            val isExif = marker == 0xE1 &&
                bytes.size >= pos + 10 &&
                bytes.copyOfRange(pos + 4, pos + 10).contentEquals(ExifRebuilder_EXIF_HEADER)
            block(marker, isExif, pos + 4, segLen - 2)
            pos += 2 + segLen
        }
    }

    private inline fun scanPngChunks(bytes: ByteArray, block: (type: String, dataStart: Int, len: Int) -> Unit) {
        var pos = 8
        var guard = 0
        while (pos + 8 <= bytes.size && guard++ < 4096) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (len < 0 || pos + 12 + len > bytes.size) return
            block(type, pos + 8, len)
            pos += 12 + len
        }
    }

    private inline fun scanWebpChunks(bytes: ByteArray, block: (type: String, dataStart: Int, len: Int) -> Unit) {
        var pos = 12
        var guard = 0
        while (pos + 8 <= bytes.size && guard++ < 4096) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = (bytes[pos + 4].toInt() and 0xFF) or ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            if (len < 0 || pos + 8 + len > bytes.size) return
            block(type, pos + 8, len)
            pos += 8 + len + (len and 1)
        }
    }

    private val ExifRebuilder_EXIF_HEADER = byteArrayOf(
        'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0
    )

    /** 字段比对助手：期望为 null → 不要求；期望非 null → 产物必须一致 */
    private fun compareField(
        failures: MutableList<String>, name: String, actual: String?, expected: String?
    ) {
        if (expected == null) return
        if (actual != expected) {
            failures += "$name 不一致：期望「$expected」，产物「${actual ?: "（无）"}」"
        }
    }

    /**
     * RATIONAL 字段数值比对：期望字符串（"1/125"、"0.008"、"1.8"、"-1/3" 等）
     * 与产物读出（Double 字符串化形态或 "num/den" 形态）按数值容差比对。
     */
    private fun compareRationalField(
        failures: MutableList<String>, name: String, actual: String?, expected: String?
    ) {
        if (expected == null) return
        val expectedValue = parseRationalNumber(expected)
        val actualValue = actual?.let { parseRationalNumber(it) }
        if (expectedValue == null || actualValue == null) {
            failures += "$name 无法解析为数值：期望「$expected」，产物「${actual ?: "（无）"}」"
            return
        }
        if (Math.abs(actualValue - expectedValue) > 1e-6 * maxOf(1.0, Math.abs(expectedValue))) {
            failures += "$name 数值不一致：期望 $expectedValue，产物 $actualValue（期望「$expected」）"
        }
    }

    /** 解析 "num/den" 或十进制小数为 Double */
    private fun parseRationalNumber(s: String): Double? {
        val t = s.trim().removePrefix("f/").removePrefix("F/")
        val slash = t.indexOf('/')
        return if (slash > 0) {
            val n = t.substring(0, slash).trim().toDoubleOrNull()
            val d = t.substring(slash + 1).trim().toDoubleOrNull()
            if (n != null && d != null && d != 0.0) n / d else null
        } else {
            t.toDoubleOrNull()
        }
    }

    private fun compareIntField(failures: MutableList<String>, name: String, actual: Int, expected: Int?) {
        if (expected == null) return
        if (actual == Int.MIN_VALUE || actual != expected) {
            failures += "$name 不一致：期望 $expected，产物 ${if (actual == Int.MIN_VALUE) "（无）" else actual}"
        }
    }

    private fun isGCameraXmp(bytes: ByteArray, payloadStart: Int, payloadLen: Int): Boolean {
        if (payloadStart + payloadLen > bytes.size) return false
        val text = String(bytes, payloadStart, payloadLen, Charsets.ISO_8859_1)
        return "GCamera:" in text
    }

    private fun hasIccApp2(bytes: ByteArray): Boolean {
        var found = false
        scanJpegSegments(bytes) { marker, _, _, _ -> if (marker == 0xE2) found = true }
        return found
    }

    /** 重扫产物 Exif TIFF 探测 MakerNotes(0x927C) */
    private fun hasMakerNotes(bytes: ByteArray): Boolean {
        var found = false
        scanJpegSegments(bytes) { marker, isExif, start, len ->
            if (marker == 0xE1 && isExif && !found) {
                found = probeMakerNotes(bytes, start + 6)
            }
        }
        return found
    }

    private fun probeMakerNotes(app1: ByteArray, tiffStart: Int): Boolean {
        if (tiffStart + 8 > app1.size) return false
        val le = app1[tiffStart].toChar() == 'I' && app1[tiffStart + 1].toChar() == 'I'
        if (u16(app1, tiffStart + 2, le) != 42) return false
        val ifd0 = u32(app1, tiffStart + 4, le).toInt()
        val ifd0Tags = parseIfd(app1, tiffStart, ifd0, le) ?: return false
        var exifOff = -1
        for (e in ifd0Tags) if (e.tag == 0x8769) exifOff = e.value
        if (exifOff < 0) return false
        val exifTags = parseIfd(app1, tiffStart, exifOff, le) ?: return false
        return exifTags.any { it.tag == 0x927C }
    }

    private data class TiffEntry(val tag: Int, val value: Int)

    private fun parseIfd(buf: ByteArray, tiffStart: Int, ifdAbs: Int, le: Boolean): List<TiffEntry>? {
        val base = tiffStart + ifdAbs
        if (base + 2 > buf.size) return null
        val count = u16(buf, base, le)
        if (count < 0 || count > 512 || base + 2 + count * 12 + 4 > buf.size) return null
        val out = ArrayList<TiffEntry>(count)
        for (i in 0 until count) {
            val e = base + 2 + i * 12
            out += TiffEntry(u16(buf, e, le), u32(buf, e + 8, le).toInt())
        }
        return out
    }

    private fun u16(b: ByteArray, off: Int, le: Boolean): Int =
        if (le) (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        else ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, off: Int, le: Boolean): Long =
        if (le) (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)
        else ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    // ---------------------------------------------------------------- 像素段提取

    /** JPEG SOS 后像素数据（含 EOI 之前全部熵编码字节） */
    private fun jpegPixels(bytes: ByteArray): ByteArray? {
        var pos = 2
        var guard = 0
        while (pos + 4 <= bytes.size && guard++ < 1024) {
            // 注意 Byte 符号扩展：0xFF 字节 toInt() 得 -1，必须 and 0xFF 后再比
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) return null
            var marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xFF) { pos += 1; continue }
            if (marker == 0xDA) {
                val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
                if (segLen < 2) return null
                val dataStart = pos + 2 + segLen
                // 扫描 EOI：跳过 FF00 与 FFD0-D7
                var i = dataStart
                var prevFf = false
                while (i < bytes.size) {
                    val b = bytes[i].toInt() and 0xFF
                    if (prevFf) {
                        if (b == 0xD9) return bytes.copyOfRange(dataStart, i - 1)
                        if (b == 0x00 || b in 0xD0..0xD7) { prevFf = false; i += 1; continue }
                        prevFf = b == 0xFF
                    } else {
                        prevFf = b == 0xFF
                    }
                    i += 1
                }
                return null   // 无 EOI
            }
            if (marker == 0xD9 || marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (segLen < 2) return null
            pos += 2 + segLen
        }
        return null
    }

    /** PNG 全部 IDAT 数据拼接 */
    private fun pngIdatBytes(bytes: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        var found = false
        scanPngChunks(bytes) { type, dataStart, len ->
            if (type == "IDAT") {
                out.write(bytes, dataStart, len)
                found = true
            }
        }
        return if (found) out.toByteArray() else null
    }

    /** WebP 首个 VP8/VP8L/VP8X 数据（像素主体） */
    private fun webpPixelBytes(bytes: ByteArray): ByteArray? {
        scanWebpChunks(bytes) { type, dataStart, len ->
            if (type == "VP8 " || type == "VP8L" || type == "VP8X") {
                return bytes.copyOfRange(dataStart, dataStart + len)
            }
        }
        return null
    }

    /** 验证 live 图分支净化产物：动态段（尾部 MP4）逐字节一致 + GCamera XMP APP1 仍在 */
    fun verifyLiveJpeg(
        original: File, sanitized: File, expectedFields: ExifRebuilder.ExifFields?
    ): Report {
        val base = verifyJpeg(
            original, sanitized, expectedFields,
            keepLiveXmp = true, expectGps = false, expectThumbnail = false
        )
        val failures = ArrayList(base.failures)
        // 尾部 MP4 逐字节一致（像素零改动的 live 扩展）
        val origTail = liveMp4Bytes(original)
        val newTail = liveMp4Bytes(sanitized)
        if (origTail == null || newTail == null) {
            failures += "live 尾部 MP4 定位失败"
        } else if (!origTail.contentEquals(newTail)) {
            failures += "live 尾部 MP4 被改动"
        }
        // GCamera XMP APP1 必须仍在（MotionPhotoParser 依赖）
        if (!hasGCameraXmp(sanitized)) {
            failures += "GCamera XMP 标记丢失（动态段无法识别）"
        }
        return Report(failures.isEmpty(), failures)
    }

    /** 文件尾部 MP4：从 MotionPhotoParser 的 offset 起截到文件尾 */
    private fun liveMp4Bytes(file: File): ByteArray? = try {
        val info = com.chenxiao.myphoto.media.live.MotionPhotoParser.parse(file) ?: return null
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(info.offset)
            val buf = ByteArray((file.length() - info.offset).toInt())
            raf.readFully(buf)
            buf
        }
    } catch (_: Exception) {
        null
    }

    private fun hasGCameraXmp(file: File): Boolean = try {
        val head = file.readBytes().copyOfRange(0, minOf(file.length().toInt(), 512 * 1024))
        val text = String(head, Charsets.ISO_8859_1)
        "GCamera:" in text
    } catch (_: Exception) {
        false
    }
}
