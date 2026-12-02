package com.chenxiao.myphoto.media.metadata

import com.drew.imaging.jpeg.JpegMetadataReader
import com.drew.imaging.jpeg.JpegSegmentReader
import com.drew.imaging.jpeg.JpegSegmentType
import com.drew.imaging.png.PngChunkReader
import com.drew.imaging.png.PngChunkType
import com.drew.metadata.exif.ExifIFD0Directory
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.drew.metadata.exif.ExifThumbnailDirectory
import com.drew.metadata.exif.GpsDirectory
import com.drew.metadata.exif.makernotes.SonyType1MakernoteDirectory
import com.drew.metadata.exif.makernotes.SonyType6MakernoteDirectory
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * SegmentInventory（方案书 §16.9，M7-T3 检测摘要 + SanitizeVerifier 断言基座）：
 * 元数据段枚举器。**基于 metadata-extractor 2.21.0**（任务书 §5 依赖白名单，AC13 双重重读验证的工具侧）。
 *
 * 能力：
 * 1. JPEG：JpegSegmentData 段级枚举 APP0..APP15 与 COM 段，分类输出（EXIF / XMP / IPTC / C2PA-JUMBF / COM / ICC / 其他）；
 *    EXIF 目录级进一步探测 GPS / IFD1 缩略图 / MakerNotes / Software 的存在（供摘要「发现 GPS/缩略图」）。
 * 2. PNG：metadata-extractor PngChunkReader 枚举 chunk，文本类（tEXt/iTXt/zTXt）与 eXIf 归类。
 * 3. WebP：自研 RIFF chunk 扫描（metadata-extractor 2.21.0 对 WebP 仅暴露 WebpDirectory 宽高/Alpha/动画
 *    4 个 tag，无 chunk 级公开枚举 API——§9.3 记录此库能力边界；扫描只读 chunk 头不读大数据）。
 *
 * 只读头段（JPEG 限段区，SOS 后熵编码区不扫；PNG/WebP 全 chunk 枚举不读大数据）。
 * 畸形结构（库抛异常）→ 调用方按「无法检测」降级，不断言失败。
 */
object SegmentInventory {

    /** 检测到的元数据项（类别语义化，摘要卡与验证断言共用） */
    data class FoundItem(
        val kind: Kind,
        val label: String,        // 展示名（摘要卡）
        val markerOrChunk: String, // "APP1"/"APP13"/"COM"/"tEXt"/"EXIF"…
        val length: Long
    )

    enum class Kind(val label: String) {
        EXIF("EXIF"),
        XMP("XMP"),
        IPTC("IPTC"),
        C2PA("C2PA/JUMBF"),
        ICC("ICC 色彩配置"),
        COM("注释 COM"),
        MAKER_NOTES("MakerNotes"),
        GPS("GPS 定位"),
        THUMBNAIL("内嵌缩略图"),
        SOFTWARE("Software"),
        OTHER("其他元数据段")
    }

    data class Inventory(
        val format: Format,
        val items: List<FoundItem>,
        /** EXIF 白名单字段是否存在（用于摘要「标准拍摄参数」展示） */
        val hasExifFields: Boolean,
        val hasGps: Boolean,
        val hasThumbnail: Boolean,
        val hasSoftware: Boolean,
        val hasMakerNotes: Boolean,
        val pixelBytes: Long   // 像素数据近似字节数（SOS→EOI / IDAT 之和 / VP8 系 chunk 数据）
    )

    enum class Format { JPEG, PNG, WEBP, UNKNOWN }

    fun detect(file: File): Inventory {
        if (!file.isFile) return emptyInventory()
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(HEADER_PROBE)
                val n = raf.read(head)
                if (n < 12) return@use emptyInventory()
                when {
                    isJpegSignature(head) -> jpeg(file)
                    isPngSignature(head) -> png(file)
                    isWebpSignature(head) -> webp(file)
                    else -> emptyInventory()
                }
            }
        } catch (_: IOException) {
            emptyInventory()
        } catch (_: OutOfMemoryError) {
            emptyInventory()
        } catch (_: Exception) {
            // metadata-extractor 对畸形文件抛各类运行时异常 → 降级空摘要
            emptyInventory()
        }
    }

    fun formatOf(file: File): Format = detect(file).format

    private fun emptyInventory() =
        Inventory(Format.UNKNOWN, emptyList(), false, false, false, false, false, 0)

    // ---------------------------------------------------------------- JPEG

    private fun jpeg(file: File): Inventory {
        val items = ArrayList<FoundItem>()

        // 1) 段级枚举（JpegSegmentData）：APP0..APP15 + COM，只读段头不解码
        //    JpegSegmentReader.readSegments(File, Iterable<JpegSegmentType>) —— 库 API（实证 2.21.0）
        //    只枚举元数据相关段（APPn + COM）；DQT/DHT/SOF/SOI 等图像结构段不进摘要。
        val segmentData = JpegSegmentReader.readSegments(file, METADATA_SEGMENT_TYPES)
        for (type in segmentData.segmentTypes) {
            val segments = segmentData.getSegments(type)
            val totalLen = segments.sumOf { it.size.toLong() }
            val appNum = (type.byteValue.toInt() and 0xFF) - 0xE0   // APP0.byteValue=0xE0，序号与 marker 偏移一致（修复原 +1 off-by-one）
            when (type) {
                JpegSegmentType.APP0 -> items += FoundItem(Kind.OTHER, "APP0 (JFIF)", "APP0", totalLen)
                        JpegSegmentType.APP1 -> {
                            // APP1 多段：按载荷内容分 Exif / XMP / GCamera live 标记 / 其他。
                            // 注意判定顺序：小米 live 图的混合 APP1 以 Adobe XMP 命名空间开头但内含
                            // GCamera: 标记（与 XMP 共写于同一载荷）——JpegSegmentRewriter 对该段按
                            // GCamera 判定保留（live 分支），此处必须同步分类为 GCamera 标记而非 XMP，
                            // 否则净化预览/结果行会谎报「移除 XMP」（实际保留）。
                            segments.forEach { payload ->
                                when {
                                    isExifPayload(payload) ->
                                        items += FoundItem(Kind.EXIF, "EXIF（含拍摄参数）", "APP1", payload.size.toLong())
                                    isGCameraPayload(payload) ->
                                        items += FoundItem(Kind.OTHER, "GCamera live 标记", "APP1", payload.size.toLong())
                                    isXmpPayload(payload) ->
                                        items += FoundItem(Kind.XMP, "XMP", "APP1", payload.size.toLong())
                                    else -> items += FoundItem(Kind.OTHER, "APP1(其他)", "APP1", payload.size.toLong())
                                }
                            }
                        }
                JpegSegmentType.APP2 -> items += FoundItem(Kind.ICC, "ICC 色彩配置", "APP2", totalLen)
                // 库枚举名无 APP11/APP13/APP14，对应 APPB/APPD/APPE（byteValue 0xEB/0xED/0xEE）
                JpegSegmentType.APPB -> items += FoundItem(Kind.C2PA, "APP11 JUMBF/C2PA", "APP11", totalLen)
                JpegSegmentType.APPD -> items += FoundItem(Kind.IPTC, "IPTC/Photoshop", "APP13", totalLen)
                JpegSegmentType.APPE -> items += FoundItem(Kind.OTHER, "APP14 Adobe", "APP14", totalLen)
                JpegSegmentType.COM -> items += FoundItem(Kind.COM, "注释 COM", "COM", totalLen)
                else -> items += FoundItem(Kind.OTHER, "APP$appNum", "APP$appNum", totalLen)
            }
        }

        // 2) EXIF 目录级精细探测：GPS / IFD1 缩略图 / MakerNotes / Software / 白名单字段
        val metadata = JpegMetadataReader.readMetadata(file)
        val hasGps = metadata.containsDirectoryOfType(GpsDirectory::class.java)
        val hasMakerNotes = metadata.containsDirectoryOfType(SonyType1MakernoteDirectory::class.java) ||
            metadata.containsDirectoryOfType(SonyType6MakernoteDirectory::class.java)
        val hasSoftware = metadata.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
            ?.containsTag(ExifIFD0Directory.TAG_SOFTWARE) ?: false
        val hasThumbnail = metadata.containsDirectoryOfType(ExifThumbnailDirectory::class.java)
        val hasExifFields = hasExifIfds(metadata)

        // 3) 像素字节数：SOS 起点到文件尾（含熵编码区与 EOI）
        val pixelBytes = estimateJpegPixelBytes(file)

        // 摘要项排序：EXIF → XMP → IPTC → C2PA → COM → ICC → 其他
        val ordered = items.sortedBy { orderOf(it.kind) }
        return Inventory(
            Format.JPEG, ordered, hasExifFields, hasGps, hasThumbnail, hasSoftware, hasMakerNotes,
            pixelBytes.coerceAtLeast(0)
        )
    }

    /** EXIF 白名单字段存在性：IFD0 / ExifIFD / GPS / IFD1 任一目录出现即视为含 EXIF 字段 */
    private fun hasExifIfds(metadata: com.drew.metadata.Metadata): Boolean =
        metadata.containsDirectoryOfType(ExifIFD0Directory::class.java) ||
            metadata.containsDirectoryOfType(ExifSubIFDDirectory::class.java) ||
            metadata.containsDirectoryOfType(GpsDirectory::class.java) ||
            metadata.containsDirectoryOfType(ExifThumbnailDirectory::class.java)

    /** 像素数据近似字节数：SOS 起点到文件尾 */
    private fun estimateJpegPixelBytes(file: File): Long {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(0)
            var pos = 2L
            var guard = 0
            while (pos + 4 <= raf.length() && guard++ < MAX_SEGMENTS) {
                raf.seek(pos)
                val b = raf.read()
                if (b != 0xFF) return 0
                val marker = raf.read()
                if (marker == 0xFF) { pos += 1; continue }
                if (marker == 0xDA) return (raf.length() - pos).coerceAtLeast(0)   // SOS 头起点 → 文件尾
                if (marker == 0xD9 || marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
                val len = readU16Be(raf)
                if (len < 2) return 0
                pos += 2 + len
            }
        }
        return 0
    }

    // ---------------------------------------------------------------- PNG

    private fun png(file: File): Inventory {
        val items = ArrayList<FoundItem>()
        var pixelBytes = 0L
        try {
            // PngChunkReader.extract(SequentialReader, Set<PngChunkType>)：全 chunk 枚举（库 API 实证）
            // extract 顺序读全文件（含 chunk 数据），用 StreamReader 包装文件流
            java.io.FileInputStream(file).use { fis ->
                val reader = com.drew.lang.StreamReader(fis)
                val chunks = PngChunkReader().extract(reader, ALL_PNG_CHUNK_TYPES)
                for (chunk in chunks) {
                    val type = chunk.type.identifier   // "tEXt"/"eXIf"/"IDAT"…
                    val len = chunk.bytes.size.toLong()
                    when (type) {
                        "tEXt", "iTXt", "zTXt" ->
                            items += FoundItem(Kind.OTHER, "文本元数据 $type", type, len)
                        "eXIf" -> items += FoundItem(Kind.EXIF, "EXIF chunk", type, len)
                        "iCCP" -> items += FoundItem(Kind.ICC, "ICC 色彩配置", type, len)
                        "IDAT" -> pixelBytes += len
                        // IHDR/PLTE/IEND/tIME/acTL/fcTL/fdAT 保留，不进摘要
                    }
                }
            }
        } catch (_: Exception) {
            // 解析失败 → 空摘要
        }
        return Inventory(Format.PNG, items.sortedBy { orderOf(it.kind) }, false, false, false, false, false, pixelBytes)
    }

    // ---------------------------------------------------------------- WebP

    /**
     * WebP：自研 RIFF chunk 扫描（metadata-extractor 2.21.0 对 WebP 仅暴露 WebpDirectory 的
     * 宽高/Alpha/动画 4 个 tag，无 chunk 级公开枚举 API——§9.3 记录此库能力边界）。
     * RIFF 头 12 字节（"RIFF" + size + "WEBP"）后逐个 chunk：4 字节类型 + 4 字节长度(LE) + 数据 + 奇数补 1。
     * 只读 chunk 头，不读大数据；畸形长度 → 停止扫描（已枚举部分仍有效）。
     */
    private fun webp(file: File): Inventory {
        val items = ArrayList<FoundItem>()
        var pixelBytes = 0L
        try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(12)
                if (raf.read(head) < 12 || String(head, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(head, 8, 4, Charsets.US_ASCII) != "WEBP"
                ) return Inventory(Format.WEBP, items, false, false, false, false, false, file.length())
                var pos = 12L
                val len = raf.length()
                var guard = 0
                while (pos + 8 <= len && guard++ < MAX_CHUNKS) {
                    raf.seek(pos)
                    val type = String(ByteArray(4).also { raf.read(it) }, Charsets.US_ASCII)
                    val cl = readU32Le(raf)
                    if (cl < 0 || pos + 8 + cl > len) break   // 畸形长度 → 停止
                    when (type) {
                        "EXIF" -> items += FoundItem(Kind.EXIF, "EXIF chunk", "EXIF", cl)
                        "XMP " -> items += FoundItem(Kind.XMP, "XMP chunk", "XMP ", cl)
                        "ICCP" -> items += FoundItem(Kind.ICC, "ICC 色彩配置", "ICCP", cl)
                        "VP8 ", "VP8L", "VP8X" -> pixelBytes += cl
                        // ANIM/ANMF/ALPH 等其余 chunk 不进摘要
                    }
                    pos += 8 + cl + (cl and 1L)   // chunk 数据 + 奇数补 1
                }
            }
        } catch (_: Exception) {
            // 解析失败 → 已枚举部分有效
        }
        return Inventory(Format.WEBP, items.sortedBy { orderOf(it.kind) }, false, false, false, false, false, pixelBytes)
    }

    private fun readU32Le(raf: RandomAccessFile): Long {
        val b = ByteArray(4)
        if (raf.read(b) < 4) return -1
        return (b[0].toLong() and 0xFF) or ((b[1].toLong() and 0xFF) shl 8) or
            ((b[2].toLong() and 0xFF) shl 16) or ((b[3].toLong() and 0xFF) shl 24)
    }

    // ---------------------------------------------------------------- 工具

    private fun orderOf(k: Kind): Int = when (k) {
        Kind.EXIF -> 0; Kind.XMP -> 1; Kind.IPTC -> 2; Kind.C2PA -> 3; Kind.COM -> 4
        Kind.ICC -> 5; Kind.MAKER_NOTES -> 6; Kind.GPS -> 7; Kind.THUMBNAIL -> 8
        Kind.SOFTWARE -> 9; Kind.OTHER -> 10
    }

    private fun isJpegSignature(head: ByteArray): Boolean =
        head.size >= 2 && (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xFF) == 0xD8

    private fun isPngSignature(head: ByteArray): Boolean {
        // PNG 签名 89 50 4E 47 0D 0A 1A 0A（注意首字节是 0x89 不是 0x8A——库会严格校验）
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (head.size < 8) return false
        return head.copyOfRange(0, 8).contentEquals(sig)
    }

    private fun isWebpSignature(head: ByteArray): Boolean =
        head.size >= 12 && String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(head, 8, 4, Charsets.US_ASCII) == "WEBP"

    private fun readU16Be(raf: RandomAccessFile): Int {
        val a = raf.read(); val b = raf.read()
        if (a < 0 || b < 0) return -1
        return (a shl 8) or b
    }

    private fun ByteArray.contentStartsWith(prefix: String): Boolean {
        val bytes = prefix.toByteArray(Charsets.ISO_8859_1)
        if (size < bytes.size) return false
        return copyOfRange(0, bytes.size).contentEquals(bytes)
    }

    /** APP1 载荷是否为 EXIF（"Exif" + 2 字节填充，规范允许填充为任意值，AndroidX 只认前 4 字节） */
    private fun isExifPayload(payload: ByteArray): Boolean =
        payload.size >= 6 && payload[0].toChar() == 'E' && payload[1].toChar() == 'x' &&
            payload[2].toChar() == 'i' && payload[3].toChar() == 'f'

    /** APP1 载荷是否为 XMP（标准 XMP 前缀或扩展 XMP 前缀） */
    private fun isXmpPayload(payload: ByteArray): Boolean =
        payload.contentStartsWith(XMP_STD_PREFIX) || payload.contentStartsWith(XMP_EXT_PREFIX)

    /**
     * APP1 载荷是否含 GCamera live 标记。
     * 判定口径与 [JpegSegmentRewriter.isGCameraXmp] / [SanitizeVerifier.isGCameraXmp] 一致
     * （"GCamera:" 子串，全载荷扫描而非仅前缀——小米混合 APP1 中标记位于 XMP 文本深处）。
     */
    private fun isGCameraPayload(payload: ByteArray): Boolean =
        "GCamera:" in String(payload, Charsets.ISO_8859_1)

    /** 元数据相关段类型（APP0..APPF + COM）；DQT/DHT/SOF/SOI 等图像结构段不枚举 */
    private val METADATA_SEGMENT_TYPES: Iterable<JpegSegmentType> = listOf(
        JpegSegmentType.APP0, JpegSegmentType.APP1, JpegSegmentType.APP2,
        JpegSegmentType.APP3, JpegSegmentType.APP4, JpegSegmentType.APP5,
        JpegSegmentType.APP6, JpegSegmentType.APP7, JpegSegmentType.APP8,
        JpegSegmentType.APP9, JpegSegmentType.APPA, JpegSegmentType.APPB,
        JpegSegmentType.APPC, JpegSegmentType.APPD, JpegSegmentType.APPE,
        JpegSegmentType.APPF, JpegSegmentType.COM
    )

    /** 全部 JPEG 段类型（APP0..APPF + COM + 其余）——段级枚举用 */
    private val ALL_JPEG_SEGMENT_TYPES: Iterable<JpegSegmentType> = JpegSegmentType.values().asList()

    /** 全部 PNG chunk 类型（库已知名单）——chunk 枚举用；未知私有 chunk 由 extract 跳过，不影响摘要 */
    private val ALL_PNG_CHUNK_TYPES: Set<PngChunkType> = setOf(
        PngChunkType.IHDR, PngChunkType.PLTE, PngChunkType.IDAT, PngChunkType.IEND,
        PngChunkType.tEXt, PngChunkType.zTXt, PngChunkType.iTXt, PngChunkType.eXIf,
        PngChunkType.iCCP, PngChunkType.tIME, PngChunkType.cHRM, PngChunkType.gAMA,
        PngChunkType.sRGB, PngChunkType.bKGD, PngChunkType.hIST, PngChunkType.tRNS,
        PngChunkType.pHYs, PngChunkType.sBIT, PngChunkType.sPLT
    )

    private const val HEADER_PROBE = 64 * 1024
    private const val MAX_SEGMENTS = 1024
    private const val MAX_CHUNKS = 4096
    /** XMP 段前缀（不带尾斜杠，兼容 "http://ns.adobe.com/xap/1.0" 与 ".../1.0/ " 两种形态） */
    private val XMP_STD_PREFIX = "http://ns.adobe.com/xap/1.0"
    private val XMP_EXT_PREFIX = "http://ns.adobe.com/xmp/extension/"
}
