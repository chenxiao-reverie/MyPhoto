package com.chenxiao.myphoto.media.metadata

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * JpegSegmentRewriter（方案书 §16.9，M7-T1）：JPEG marker 流段级裁剪器。
 *
 * 处理模型（纯字节操作，零重编码）：
 * - 保留：SOI、APP0(JFIF)、APP2(ICC 色彩配置)、DQT、SOF(所有 SOF 子型)、DHT、
 *   SOS + 熵编码像素数据（扫描至 EOI）、EOI；
 * - 重建：EXIF APP1（内容替换为 [ExifRebuilder] 产物，长度重算）——本类只负责「替换指定 APP1」，
 *   重建逻辑在 ExifRebuilder；
 * - 保留（live 分支）：GCamera XMP 独立 APP1（live 标记，MotionPhotoParser 依赖其文本）；
 * - 去除：其余全部 APP 段（含独立 XMP APP1、APP11 JUMBF/C2PA、APP13 IPTC/Photoshop、
 *   APP14 Adobe）、COM 注释、APP13/APP14 等。
 *
 * 畸形段防御（DoD）：假 EOI（SOS 前出现）、非法长度（len<2 或越界）、SOS 后找不到 EOI、
 * 文件不以 SOI 开头 → 抛 MalformedJpegException，调用方不产坏文件。
 *
     * 输出规则：保留段按原顺序原样字节输出；EXIF APP1 由调用方通过 [rewrite] 的 exifReplacement 指定替换载荷。
     */
object JpegSegmentRewriter {

    /** 保留清单（语义即方案书 §16.9 白名单） */
    private const val MARKER_APP0 = 0xE0
    private const val MARKER_APP2 = 0xE2
    private const val MARKER_APP1 = 0xE1
    private const val MARKER_COM = 0xFE
    private const val MARKER_SOS = 0xDA
    private const val MARKER_EOI = 0xD9
    private const val MARKER_SOI = 0xD8
    private const val MARKER_DQT = 0xDB
    private const val MARKER_DHT = 0xC4
    private const val MARKER_DAC = 0xCC

    private val SOF_MARKERS = setOf(
        0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF
    )

    /** EXIF APP1 的 6 字节前缀 "Exif\0\0" */
    private val EXIF_HEADER = byteArrayOf(
        'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(),
        'f'.code.toByte(), 0, 0
    )

    /** XMP APP1 的命名空间前缀（http://ns.adobe.com/xap/1.0/ 与扩展 1.0/ 类型） */
    private val XMP_PREFIXES = listOf(
        "http://ns.adobe.com/xap/1.0/",
        "http://ns.adobe.com/xmp/extension/",
        "http://ns.adobe.com/xmp/sType/GenericFlag" // 部分工具写入的变体前缀
    )

    /** GCamera XMP 独立 APP1 的特征子串（live 标记，MotionPhotoParser 级 1/2 依赖这些文本） */
    private const val GCAMERA_MARK = "GCamera:"

    class MalformedJpegException(message: String) : IOException(message)

    data class Result(
        val bytes: ByteArray,
        /** 各 marker 处理动作（检测摘要用：出现哪些段） */
        val actions: List<Pair<Int, SegmentAction>>
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as Result
            return bytes.contentEquals(other.bytes) && actions == other.actions
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + actions.hashCode()
    }

    enum class SegmentAction { KEEP, DROP, REBUILD_EXIF, KEEP_LIVE_XMP, PIXELS }

    /**
     * 重组 JPEG 字节。
     * @param source 原始 JPEG 字节（完整文件）
     * @param exifReplacement EXIF APP1 的新载荷（**含 "Exif\0\0" 前缀的完整 APP1 载荷**，
     *        即 [ExifRebuilder.rebuild] 的输出形态）；null = 删除 EXIF APP1；
     *        原始文件无 EXIF APP1 时此参数被忽略
     * @param keepLiveXmp true = 保留带 GCamera 标记的独立 XMP APP1（live 分支）
     * @throws MalformedJpegException 畸形段/结构不完整（调用方须保原文件、不产坏文件）
     */
    fun rewrite(
        source: ByteArray,
        exifReplacement: ByteArray? = null,
        keepLiveXmp: Boolean = false
    ): Result {
        if (source.size < 4 || source[0] != 0xFF.toByte() || source[1] != 0xD8.toByte()) {
            throw MalformedJpegException("不以 SOI(FFD8) 开头，不是 JPEG")
        }
        val out = ByteArrayOutputStream(source.size)
        out.write(0xFF); out.write(0xD8)
        val actions = ArrayList<Pair<Int, SegmentAction>>()

        var pos = 2L
        var sawSos = false
        var sawEoi = false
        var sawExifApp1 = false
        var guard = 0

        while (pos < source.size) {
            if (guard++ > MAX_SEGMENTS) {
                throw MalformedJpegException("段数量超过上限 $MAX_SEGMENTS（疑似损坏）")
            }
            val b = source[pos.toInt()].toInt() and 0xFF
            if (b != 0xFF) {
                // SOS 之后的熵编码区不应出现这里（由 SOS 分支消费），此处非 FF 即畸形
                if (sawSos) throw MalformedJpegException("SOS 后段区出现非 FF 字节 @$pos")
                throw MalformedJpegException("期待 FF marker @$pos，实际 0x${b.toString(16)}")
            }
            // 填充字节 FF FF 跳过
            if (pos + 1 >= source.size) throw MalformedJpegException("marker 字节不完整（文件截断）")
            var marker = source[(pos + 1).toInt()].toInt() and 0xFF
            if (marker == 0xFF) { pos += 1; continue }

            when {
                marker == MARKER_SOI -> throw MalformedJpegException("文件中途出现第二 SOI @$pos")
                marker == MARKER_EOI -> {
                    // 提前出现的 EOI（假 EOI）：若尚未见 SOS → 畸形；已见 SOS 则正常结束
                    out.write(0xFF); out.write(MARKER_EOI)
                    sawEoi = true
                    actions += marker to SegmentAction.KEEP
                    break
                }
                marker == MARKER_SOS -> {
                    val segLen = segLenOrThrow(source, pos, marker)
                    val headerEnd = pos + 2 + segLen
                    // SOS 头原样保留
                    writeBytes(out, source, pos, (2 + segLen).toLong())
                    actions += marker to SegmentAction.KEEP
                    sawSos = true
                    // 熵编码数据：扫描至 EOI（跳过 FF00 字节填充与 FFD0-FFD7 重启标记）
                    val eoi = scanToEoi(source, headerEnd)
                        ?: throw MalformedJpegException("SOS 后未找到 EOI（像素数据不完整）")
                    writeBytes(out, source, headerEnd, eoi - headerEnd)
                    out.write(0xFF); out.write(MARKER_EOI)
                    sawEoi = true
                    actions += marker to SegmentAction.PIXELS
                    pos = eoi + 2
                    // live 分支：EOI 之后的尾部字节（动态照片 MP4 段，GCamera 容器形态）原样保留。
                    // 非 live 文件 EOI 即文件尾，此区间为空，行为不变。
                    if (keepLiveXmp && pos < source.size) {
                        writeBytes(out, source, pos, source.size - pos)
                        actions += MARKER_EOI to SegmentAction.KEEP_LIVE_XMP
                    }
                    break
                }
                marker == MARKER_COM -> {
                    val segLen = segLenOrThrow(source, pos, marker)
                    actions += marker to SegmentAction.DROP
                    pos += 2 + segLen
                }
                marker in 0xE0..0xEF -> {
                    val segLen = segLenOrThrow(source, pos, marker)
                    val payload = source.copyOfRange(
                        (pos + 4).toInt(),
                        (pos + 2 + segLen).coerceAtMost(source.size.toLong()).toInt()
                    )
                    when (marker) {
                        MARKER_APP0 -> {
                            // JFIF/EXT 原样保留
                            writeBytes(out, source, pos, (2 + segLen).toLong())
                            actions += marker to SegmentAction.KEEP
                        }
                        MARKER_APP2 -> {
                            // ICC 色彩配置原样保留（显示不偏色）
                            writeBytes(out, source, pos, (2 + segLen).toLong())
                            actions += marker to SegmentAction.KEEP
                        }
                        MARKER_APP1 -> {
                            if (isExifApp1(payload)) {
                                sawExifApp1 = true
                                if (exifReplacement != null) {
                                    // 契约：exifReplacement 为含 "Exif\0\0" 前缀的完整载荷
                                    // （ExifRebuilder.rebuild 输出即此形态），直接写入，不再拼头。
                                    writeApp1(out, exifReplacement)
                                    actions += marker to SegmentAction.REBUILD_EXIF
                                } else {
                                    actions += marker to SegmentAction.DROP
                                }
                            } else if (keepLiveXmp && isGCameraXmp(payload)) {
                                writeBytes(out, source, pos, (2 + segLen).toLong())
                                actions += marker to SegmentAction.KEEP_LIVE_XMP
                            } else {
                                // 独立 XMP APP1 与其余 APP1 内容一律去除
                                actions += marker to SegmentAction.DROP
                            }
                        }
                        else -> actions += marker to SegmentAction.DROP // APP3..APP15 全去
                    }
                    pos += 2 + segLen
                }
                marker in SOF_MARKERS -> {
                    val segLen = segLenOrThrow(source, pos, marker)
                    writeBytes(out, source, pos, (2 + segLen).toLong())
                    actions += marker to SegmentAction.KEEP
                    pos += 2 + segLen
                }
                marker == MARKER_DQT || marker == MARKER_DHT || marker == MARKER_DAC -> {
                    val segLen = segLenOrThrow(source, pos, marker)
                    writeBytes(out, source, pos, (2 + segLen).toLong())
                    actions += marker to SegmentAction.KEEP
                    pos += 2 + segLen
                }
                marker == 0xDD -> { // DRI
                    val segLen = segLenOrThrow(source, pos, marker)
                    writeBytes(out, source, pos, (2 + segLen).toLong())
                    actions += marker to SegmentAction.KEEP
                    pos += 2 + segLen
                }
                // 无长度 marker：RST0-7 / TEM；SOI/SOS/EOI 已在上面处理
                marker == 0x01 || marker in 0xD0..0xD7 -> {
                    if (sawSos) throw MalformedJpegException("SOS 前出现 RST/TEM @$pos")
                    writeBytes(out, source, pos, 2L)
                    actions += marker to SegmentAction.KEEP
                    pos += 2
                }
                else -> throw MalformedJpegException("未知 marker 0x${marker.toString(16).uppercase()} @$pos")
            }
        }

        if (!sawSos) throw MalformedJpegException("未找到 SOS（无像素数据）")
        if (!sawEoi) throw MalformedJpegException("未找到 EOI（文件截断）")

        return Result(out.toByteArray(), actions)
    }

    /** 原文件是否含 EXIF APP1（决定 exifReplacement 是否生效；供检测摘要用） */
    fun hasExifApp1(source: ByteArray): Boolean {
        if (source.size < 4 || source[0] != 0xFF.toByte() || source[1] != 0xD8.toByte()) return false
        var pos = 2L
        var guard = 0
        while (pos + 4 <= source.size && guard++ < MAX_SEGMENTS) {
            if (source[pos.toInt()] != 0xFF.toByte()) return false
            val marker = source[(pos + 1).toInt()].toInt() and 0xFF
            if (marker == 0xFF) { pos += 1; continue }
            if (marker == MARKER_SOS || marker == MARKER_EOI) return false
            val segLen = ((source[(pos + 2).toInt()].toInt() and 0xFF) shl 8) or
                (source[(pos + 3).toInt()].toInt() and 0xFF)
            if (segLen < 2) return false
            if (marker == MARKER_APP1) {
                val payload = source.copyOfRange(
                    (pos + 4).toInt(), (pos + 2 + segLen).coerceAtMost(source.size.toLong()).toInt()
                )
                if (isExifApp1(payload)) return true
            }
            pos += 2 + segLen
        }
        return false
    }

    private fun isExifApp1(payload: ByteArray): Boolean =
        payload.size >= EXIF_HEADER.size && payload.copyOfRange(0, EXIF_HEADER.size)
            .contentEquals(EXIF_HEADER)

    private fun isGCameraXmp(payload: ByteArray): Boolean {
        val text = String(payload, Charsets.ISO_8859_1)
        return GCAMERA_MARK in text
    }

    private fun segLenOrThrow(source: ByteArray, pos: Long, marker: Int): Int {
        if (pos + 4 > source.size) {
            throw MalformedJpegException("段长度字段不完整（marker 0x${marker.toString(16).uppercase()} @$pos）")
        }
        val len = ((source[(pos + 2).toInt()].toInt() and 0xFF) shl 8) or
            (source[(pos + 3).toInt()].toInt() and 0xFF)
        if (len < 2) throw MalformedJpegException("非法段长度 $len（marker 0x${marker.toString(16).uppercase()} @$pos）")
        if (pos + 2 + len > source.size) {
            throw MalformedJpegException("段长度 $len 越界（marker 0x${marker.toString(16).uppercase()} @$pos，文件剩余 ${source.size - pos - 2} 字节）")
        }
        return len
    }

    /** SOS 后扫描 EOI：跳过 FF00（字节填充）与 FFD0–FFD7（重启标记） */
    private fun scanToEoi(source: ByteArray, from: Long): Long? {
        var i = from
        var prevFf = false
        while (i < source.size) {
            val b = source[i.toInt()].toInt() and 0xFF
            if (prevFf) {
                if (b == 0xD9) return i - 1          // EOI 的 FF 位置
                if (b == 0x00 || b in 0xD0..0xD7) { prevFf = false; i += 1; continue }
                // 其他 FFxx（如 FFE0/FFDA 不应出现在熵编码区，但 FF 后非 00/D0-D7/D9 视为数据继续）
                prevFf = b == 0xFF
                i += 1
            } else {
                prevFf = b == 0xFF
                i += 1
            }
        }
        return null
    }

    private fun writeBytes(out: ByteArrayOutputStream, source: ByteArray, from: Long, len: Long) {
        val start = from.toInt()
        val n = len.toInt()
        if (n > 0) out.write(source, start, n)
    }

    private fun writeApp1(out: ByteArrayOutputStream, payloadWithExifHeader: ByteArray) {
        val total = 2 + payloadWithExifHeader.size          // 长度字段含自身 2 字节
        if (total > 0xFFFF) throw MalformedJpegException("重建 EXIF APP1 超长（$total > 65535）")
        out.write(0xFF); out.write(MARKER_APP1)
        out.write(total shr 8); out.write(total and 0xFF)
        out.write(payloadWithExifHeader)
    }

    /** 文件级便捷入口：[sourceFile] 原样读出再 rewrite；IO 错误原样抛出 */
    fun rewriteFile(sourceFile: File, exifReplacement: ByteArray? = null, keepLiveXmp: Boolean = false): Result =
        sourceFile.readBytes().let { rewrite(it, exifReplacement, keepLiveXmp) }

    private const val MAX_SEGMENTS = 1024
}
