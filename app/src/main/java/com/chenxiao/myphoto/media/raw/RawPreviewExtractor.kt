package com.chenxiao.myphoto.media.raw

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * RawPreviewExtractor（方案书 §16.2 / D1 一期嵌入预览）：
 *
 * 1. TIFF 系（ARW/DNG）→ 从 IFD0 出发 BFS 遍历 后继 IFD 链 + SubIFD（0x014A）；
 * 2. 每个 IFD 收集候选预览条目：JPEGInterchangeFormat(0x0201)/Length(0x0202)、
 *    JPEG 压缩 Strip(0x0111 StripOffsets / 0x0117 StripByteCounts，多 strip 连续按整段、不连续内存拼接)；
 * 3. 候选必须通过 JPEG 结构校验（SOI → 段遍历 → SOF 取真实宽高 → SOS → 扫描 EOI），以校验后的真实尺寸参与排序；
 * 4. 取像素面积最大者（并列取字节多者）返回字节段 → Coil 显示 / M6-T6 导出 JPG 复用；
 * 5. 兜底（R2「个别 ARW 预览条目非标准」）：TIFF 路径无命中时全文件扫描 SOI，按 SOF 尺寸取最大。
 *
 * 只读头部 IFD 结构 + 候选字节段，不解码 RAW 数据；纯 Kotlin 无 NDK。
 * metadata-extractor 为白名单可选项：本期以 JPEG 结构扫描兜底替代（任务书 §9.3 记录）。
 */
object RawPreviewExtractor {

    data class RawPreview(
        /** 内嵌 JPEG 字节；IFD0 Orientation≠1 且 JPEG 自身无 EXIF 时已注入最小 Exif APP1（见 [withExifOrientation]） */
        val jpeg: ByteArray,
        /** 存储态（未旋转）宽高 */
        val width: Int,
        val height: Int,
        /** 文件内起始字节；内存拼接的多 strip 为 -1 */
        val offset: Long,
        val viaFallback: Boolean,
        /** RAW IFD0 的 Orientation（1..8；非 TIFF/兜底/无标签为 1） */
        val orientation: Int = 1
    )

    /** 提取失败/非 RAW 返回 null（UI 降级占位图标，方案书 §6）。 */
    fun extract(file: File): RawPreview? {
        if (!file.isFile || file.length() < 8) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val reader = FileReader(raf)
                val candidates = ArrayList<Candidate>()
                val tiff = TiffHeader.parse(reader)
                if (tiff != null) collectFromTiff(reader, tiff, candidates)
                val viaFallback = candidates.isEmpty()
                if (viaFallback) {
                    scanJpegs(reader, candidates)
                    if (candidates.isEmpty()) return null
                }
                val best = candidates.maxWith(
                    compareBy<Candidate> { it.width.toLong() * it.height }.thenBy { it.length }
                )
                val raw = best.assembled ?: reader.bytes(best.offset, best.length.toInt()) ?: return null
                // 竖拍 ARW 实测：预览 JPEG 自身无 EXIF，方向只在 RAW 的 IFD0 Orientation（=8），
                // 需注入后 Coil 才会按拍摄方向显示（任务书 §9.3 记录）
                val orientation = if (viaFallback) 1 else readOrientation(reader, tiff)
                RawPreview(withExifOrientation(raw, orientation), best.width, best.height, best.offset, viaFallback, orientation)
            }
        } catch (_: IOException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** IFD0 的 Orientation（0x0112，SHORT）；越界值视为 1 */
    private fun readOrientation(reader: Reader, tiff: TiffHeader?): Int {
        if (tiff == null) return 1
        val v = parseIfd(reader, tiff.firstIfd, tiff.littleEndian)?.entry(0x0112)?.first() ?: return 1
        return if (v in 1..8) v.toInt() else 1
    }

    /**
     * 给没有 EXIF 的预览 JPEG 注入仅含 Orientation 的最小 Exif APP1（SOI 之后）。
     * 已含 Exif 段或 Orientation 为 1 时原样返回。LE TIFF，共 26 字节：
     * II 2A00 0800 0000 | 01 00 | 12 01 03 00 01 00 00 00 | oo 00 00 00 | 0000 0000
     */
    internal fun withExifOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        if (orientation !in 2..8 || jpeg.size < 4 || hasExifSegment(jpeg)) return jpeg
        val tiff = ByteArray(26)
        tiff[0] = 'I'.code.toByte(); tiff[1] = 'I'.code.toByte()
        tiff[2] = 0x2A
        tiff[4] = 8                                                      // IFD0 @8
        tiff[8] = 1                                                      // 1 entry（@8..9）
        tiff[10] = 0x12; tiff[11] = 0x01                                 // tag 0x0112 Orientation（@10..11）
        tiff[12] = 3                                                     // type SHORT（@12..13）
        tiff[14] = 1                                                     // count 1（@14..17）
        tiff[18] = orientation.toByte()                                  // value（@18..21）
        // @22..25 next IFD = 0
        val app1 = ByteArray(4 + 6 + tiff.size)
        app1[0] = 0xFF.toByte(); app1[1] = 0xE1.toByte()
        val len = 2 + 6 + tiff.size
        app1[2] = (len shr 8).toByte(); app1[3] = len.toByte()
        val exif = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)
        System.arraycopy(exif, 0, app1, 4, 6)
        System.arraycopy(tiff, 0, app1, 10, tiff.size)
        val out = ByteArray(jpeg.size + app1.size)
        out[0] = 0xFF.toByte(); out[1] = 0xD8.toByte()
        System.arraycopy(app1, 0, out, 2, app1.size)
        System.arraycopy(jpeg, 2, out, 2 + app1.size, jpeg.size - 2)
        return out
    }

    private val EXIF_MAGIC = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)

    private fun hasExifSegment(jpeg: ByteArray): Boolean {
        var pos = 2
        while (pos + 4 <= jpeg.size && jpeg[pos] == 0xFF.toByte()) {
            val marker = jpeg[pos + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) break
            val len = ((jpeg[pos + 2].toInt() and 0xFF) shl 8) or (jpeg[pos + 3].toInt() and 0xFF)
            if (marker == 0xE1 && pos + 10 <= jpeg.size && jpeg.copyOfRange(pos + 4, pos + 10).contentEquals(EXIF_MAGIC)) return true
            if (len < 2) break
            pos += 2 + len
        }
        return false
    }

    // ---------------------------------------------------------------- 字节读取抽象

    private abstract class Reader {
        abstract val length: Long
        /** 精确读取 n 字段，越界返回 null */
        abstract fun bytes(pos: Long, n: Int): ByteArray?
        /** 读取至多 len 字节进 dst[0..]，返回实际读取数（EOF 返回 0） */
        abstract fun read(pos: Long, dst: ByteArray, len: Int): Int

        fun u16(pos: Long, le: Boolean): Int? = bytes(pos, 2)?.let { u16(it, 0, le) }
        fun u32(pos: Long, le: Boolean): Long? = bytes(pos, 4)?.let { u32(it, 0, le) }

        companion object {
            fun u16(b: ByteArray, off: Int, le: Boolean): Int =
                if (le) (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
                else ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

            fun u32(b: ByteArray, off: Int, le: Boolean): Long {
                var v = 0L
                if (le) {
                    for (i in 3 downTo 0) v = (v shl 8) or (b[off + i].toInt() and 0xFF).toLong()
                } else {
                    for (i in 0..3) v = (v shl 8) or (b[off + i].toInt() and 0xFF).toLong()
                }
                return v
            }
        }
    }

    private class FileReader(private val raf: RandomAccessFile) : Reader() {
        override val length: Long get() = raf.length()

        override fun bytes(pos: Long, n: Int): ByteArray? {
            if (pos < 0 || n < 0 || pos + n > length) return null
            val buf = ByteArray(n)
            raf.seek(pos)
            raf.readFully(buf)
            return buf
        }

        override fun read(pos: Long, dst: ByteArray, len: Int): Int {
            if (pos < 0 || pos >= length) return 0
            raf.seek(pos)
            return raf.read(dst, 0, minOf(len.toLong(), length - pos).toInt()).coerceAtLeast(0)
        }
    }

    /** 内存读取器（多 strip 拼接校验用，不落临时文件） */
    private class MemReader(private val data: ByteArray) : Reader() {
        override val length: Long get() = data.size.toLong()

        override fun bytes(pos: Long, n: Int): ByteArray? {
            if (pos < 0 || n < 0 || pos + n > length) return null
            return data.copyOfRange(pos.toInt(), (pos + n).toInt())
        }

        override fun read(pos: Long, dst: ByteArray, len: Int): Int {
            if (pos < 0 || pos >= length) return 0
            val n = minOf(len.toLong(), length - pos).toInt()
            System.arraycopy(data, pos.toInt(), dst, 0, n)
            return n
        }
    }

    // ---------------------------------------------------------------- TIFF 结构

    private class TiffHeader(val littleEndian: Boolean, val firstIfd: Long) {
        companion object {
            fun parse(reader: Reader): TiffHeader? {
                val h = reader.bytes(0, 8) ?: return null
                val little = when {
                    h[0] == 'I'.code.toByte() && h[1] == 'I'.code.toByte() -> true
                    h[0] == 'M'.code.toByte() && h[1] == 'M'.code.toByte() -> false
                    else -> return null
                }
                if (Reader.u16(h, 2, little) != 42) return null   // BigTIFF(43) 等走兜底扫描
                val first = Reader.u32(h, 4, little) ?: return null
                if (first !in 8 until reader.length) return null
                return TiffHeader(little, first)
            }
        }
    }

    private class Entry(val type: Int, val count: Long, val values: LongArray) {
        fun first(): Long? = values.firstOrNull()
    }

    private class Ifd(val entries: Map<Int, Entry>, val nextIfd: Long?) {
        fun entry(tag: Int): Entry? = entries[tag]
        fun long(tag: Int): Long? = entries[tag]?.first()
    }

    private fun collectFromTiff(reader: Reader, tiff: TiffHeader, out: MutableList<Candidate>) {
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        queue.add(tiff.firstIfd)
        while (queue.isNotEmpty() && visited.size < MAX_IFDS) {
            val offset = queue.removeFirst()
            if (offset !in 1 until reader.length || !visited.add(offset)) continue
            val ifd = parseIfd(reader, offset, tiff.littleEndian) ?: continue
            collectFromIfd(reader, ifd, out)
            ifd.nextIfd?.let { queue.add(it) }
            ifd.entry(TAG_SUB_IFDS)?.values?.forEach { if (it > 0) queue.add(it) }
        }
    }

    private fun parseIfd(reader: Reader, offset: Long, le: Boolean): Ifd? {
        val count = reader.u16(offset, le) ?: return null
        if (count == 0 || count > MAX_ENTRIES_PER_IFD) return null
        val entries = HashMap<Int, Entry>(count)
        for (i in 0 until count) {
            val pos = offset + 2 + i * 12L
            val raw = reader.bytes(pos, 12) ?: return null
            val tag = Reader.u16(raw, 0, le)
            val type = Reader.u16(raw, 2, le)
            val cnt = Reader.u32(raw, 4, le)
            val typeSize = TYPE_SIZES[type] ?: continue
            if (cnt <= 0) {
                entries[tag] = Entry(type, 0, LongArray(0))
                continue
            }
            if (cnt > MAX_VALUE_COUNT) continue
            val total = cnt * typeSize
            val values: LongArray = if (total <= 4) {
                readValues(raw, 8, type, cnt.toInt(), le)
            } else {
                val valueOffset = Reader.u32(raw, 8, le)
                val buf = reader.bytes(valueOffset, total.toInt()) ?: continue
                readValues(buf, 0, type, cnt.toInt(), le)
            }
            entries[tag] = Entry(type, cnt, values)
        }
        val next = reader.u32(offset + 2 + count * 12L, le)?.takeIf { it in 1 until reader.length }
        return Ifd(entries, next)
    }

    /** 按 TIFF 字段类型逐值读取整数值（非整数类型 RATIONAL/FLOAT/DOUBLE 返回 0 占位，本项目不使用） */
    private fun readValues(buf: ByteArray, start: Int, type: Int, count: Int, le: Boolean): LongArray {
        val typeSize = TYPE_SIZES[type] ?: return LongArray(0)
        val out = LongArray(count)
        for (i in 0 until count) {
            val p = start + i * typeSize
            if (p + typeSize > buf.size) return LongArray(0)
            out[i] = when (type) {
                TYPE_BYTE, TYPE_ASCII, TYPE_UNDEFINED -> (buf[p].toInt() and 0xFF).toLong()
                TYPE_SBYTE -> buf[p].toLong()
                TYPE_SHORT -> Reader.u16(buf, p, le).toLong()
                TYPE_SSHORT -> Reader.u16(buf, p, le).toShort().toLong()
                TYPE_LONG, TYPE_IFD -> Reader.u32(buf, p, le)
                TYPE_SLONG -> Reader.u32(buf, p, le).toInt().toLong()
                else -> 0L
            }
        }
        return out
    }

    private fun collectFromIfd(reader: Reader, ifd: Ifd, out: MutableList<Candidate>) {
        // (a) JPEGInterchangeFormat / Length：DNG 预览 IFD、Sony ARW 主预览（A7C ~1616×1080）
        val jif = ifd.long(TAG_JPEG_INTERCHANGE_FORMAT)
        val jifLen = ifd.long(TAG_JPEG_INTERCHANGE_FORMAT_LENGTH)
        if (jif != null && jif > 0 && jifLen != null && jifLen > 0) {
            addRangeCandidate(reader, out, jif, jifLen)
        }
        // (b) JPEG 压缩 Strip：老式 TIFF/EP、IFD1 缩略图
        val offsets = ifd.entry(TAG_STRIP_OFFSETS)?.values
        val counts = ifd.entry(TAG_STRIP_BYTE_COUNTS)?.values
        if (offsets != null && counts != null && offsets.isNotEmpty() && offsets.size == counts.size) {
            val total = counts.sum()
            when {
                offsets.size == 1 -> if (total > 0) addRangeCandidate(reader, out, offsets[0], total)
                total in 1..MAX_ASSEMBLE_BYTES -> {
                    val contiguous = (1 until offsets.size).all { offsets[it] == offsets[it - 1] + counts[it - 1] }
                    if (contiguous) {
                        addRangeCandidate(reader, out, offsets[0], total)
                    } else {
                        // 非连续多 strip：内存拼接后按内存 JPEG 校验
                        val assembled = ByteArray(total.toInt())
                        var filled = 0
                        for (i in offsets.indices) {
                            val piece = reader.bytes(offsets[i], counts[i].toInt()) ?: return
                            System.arraycopy(piece, 0, assembled, filled, piece.size)
                            filled += piece.size
                        }
                        JpegStructure.probe(MemReader(assembled), 0, assembled.size.toLong())?.let { info ->
                            out += Candidate(info.width, info.height, filled.toLong(), -1L, assembled)
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    private fun addRangeCandidate(reader: Reader, out: MutableList<Candidate>, offset: Long, declaredLength: Long) {
        if (offset !in 1 until reader.length) return
        // 声明长度只作扫描上限参考；以 JPEG 结构校验出的 EOI 为准（容错 +64KB）
        val limit = minOf(reader.length, offset + declaredLength + 64L * 1024L)
        val info = JpegStructure.probe(reader, offset, limit) ?: return
        val length = info.end - offset
        if (length !in 8..MAX_ASSEMBLE_BYTES) return
        out += Candidate(info.width, info.height, length, offset, null)
    }

    // ---------------------------------------------------------------- 兜底：全文件 SOI 扫描（R2）

    private fun scanJpegs(reader: Reader, out: MutableList<Candidate>) {
        val window = ByteArray(SCAN_WINDOW_BYTES)
        var pos = 0L
        var scanned = 0L
        while (pos < reader.length && scanned < MAX_SCAN_BYTES && out.size < MAX_CANDIDATES) {
            val n = reader.read(pos, window, window.size)
            if (n <= 0) break
            var i = 0
            while (i < n - 2) {
                if (window[i] == 0xFF.toByte() && window[i + 1] == 0xD8.toByte() && window[i + 2] == 0xFF.toByte()) {
                    val abs = pos + i
                    val info = JpegStructure.probe(reader, abs, reader.length)
                    if (info != null) {
                        val length = info.end - abs
                        if (length in 8..MAX_ASSEMBLE_BYTES) {
                            out += Candidate(info.width, info.height, length, abs, null)
                        }
                    }
                    i += 3
                } else {
                    i++
                }
            }
            if (n < window.size) break
            pos += (n - SCAN_OVERLAP_BYTES).coerceAtLeast(1)
            scanned += n
        }
    }

    // ---------------------------------------------------------------- JPEG 结构校验

    private class JpegInfo(val width: Int, val height: Int, val end: Long)   // end 为 exclusive

    private object JpegStructure {
        private val SOF_MARKERS = setOf(
            0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF
        )

        /** 从 [start] 解析 JPEG：SOI → 段遍历（SOF 取宽高）→ SOS → 扫描 EOI；不完整返回 null */
        fun probe(reader: Reader, start: Long, limit: Long): JpegInfo? {
            val h = reader.bytes(start, 4) ?: return null
            if (h[0] != 0xFF.toByte() || h[1] != 0xD8.toByte() || h[2] != 0xFF.toByte()) return null
            var pos = start + 2
            var width = 0
            var height = 0
            var guard = 0
            while (guard++ < MAX_SEGMENTS) {
                val m = reader.bytes(pos, 4) ?: return null
                if (m[0] != 0xFF.toByte()) return null
                val marker = m[1].toInt() and 0xFF
                if (marker == 0xFF) { pos += 1; continue }                               // 填充字节
                if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue } // 无长度段
                if (marker == 0xD9) return null                                          // 空 JPEG（SOS 前 EOI）
                val segLen = Reader.u16(m, 2, false)
                if (segLen < 2) return null
                if (marker in SOF_MARKERS) {
                    val seg = reader.bytes(pos + 4, 5) ?: return null
                    height = Reader.u16(seg, 1, false)
                    width = Reader.u16(seg, 3, false)
                }
                if (marker == 0xDA) {                                                    // SOS → 熵编码数据
                    val end = findEoi(reader, pos + 2 + segLen, limit) ?: return null
                    return if (width > 0 && height > 0) JpegInfo(width, height, end) else null
                }
                pos += 2 + segLen
            }
            return null
        }

        /** 从 [from] 起扫描 EOI(FFD9)；自动跳过熵编码字节填充 FF00 与重启标记 FFD0–FFD7 */
        private fun findEoi(reader: Reader, from: Long, limit: Long): Long? {
            if (from < 0) return null
            val buf = ByteArray(EOI_SCAN_CHUNK)
            var pos = from
            var prevWasFF = false
            while (pos < limit) {
                val n = reader.read(pos, buf, minOf(buf.size.toLong(), limit - pos).toInt())
                if (n <= 0) return null
                for (i in 0 until n) {
                    val b = buf[i].toInt() and 0xFF
                    if (prevWasFF && b == 0xD9) return pos + i + 1
                    prevWasFF = b == 0xFF
                }
                pos += n
            }
            return null
        }
    }

    private class Candidate(
        val width: Int,
        val height: Int,
        val length: Long,
        val offset: Long,
        val assembled: ByteArray?
    )

    // 常量（object 内不允许 companion，直接声明）
    private const val TAG_STRIP_OFFSETS = 0x0111
    private const val TAG_STRIP_BYTE_COUNTS = 0x0117
    private const val TAG_SUB_IFDS = 0x014A
    private const val TAG_JPEG_INTERCHANGE_FORMAT = 0x0201
    private const val TAG_JPEG_INTERCHANGE_FORMAT_LENGTH = 0x0202

    private const val TYPE_BYTE = 1
    private const val TYPE_ASCII = 2
    private const val TYPE_SHORT = 3
    private const val TYPE_LONG = 4
    private const val TYPE_SBYTE = 6
    private const val TYPE_UNDEFINED = 7
    private const val TYPE_SSHORT = 8
    private const val TYPE_SLONG = 9
    private const val TYPE_IFD = 13

    private val TYPE_SIZES: Map<Int, Int> = mapOf(
        1 to 1, 2 to 1, 3 to 2, 4 to 4, 5 to 8, 6 to 1, 7 to 1, 8 to 2, 9 to 4, 10 to 8,
        11 to 4, 12 to 8, 13 to 4, 16 to 8, 17 to 8, 18 to 8
    )

    private const val MAX_IFDS = 256
    private const val MAX_ENTRIES_PER_IFD = 512
    private const val MAX_VALUE_COUNT = 4096
    private const val MAX_SEGMENTS = 512
    private const val MAX_CANDIDATES = 64
    private const val MAX_ASSEMBLE_BYTES = 64L * 1024 * 1024
    private const val MAX_SCAN_BYTES = 256L * 1024 * 1024
    private const val SCAN_WINDOW_BYTES = 4 * 1024 * 1024
    private const val SCAN_OVERLAP_BYTES = 16
    private const val EOI_SCAN_CHUNK = 256 * 1024
}
