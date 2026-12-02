package com.chenxiao.myphoto.media.raw

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

private const val TYPE_SHORT = 3
private const val TYPE_LONG = 4
private const val TAG_JIF = 0x0201
private const val TAG_JIF_LEN = 0x0202
private const val TAG_SUB_IFDS = 0x014A
private const val TAG_STRIP_OFFSETS = 0x0111
private const val TAG_STRIP_COUNTS = 0x0117

/**
 * TIFF 系嵌入预览提取（方案书 §16.2，任务书 §4 测试基线「TIFF 预览解析」）。
 * 用构造的最小 TIFF + 结构合法的 JPEG 验证：IFD0/SubIFD/后继 IFD 遍历、JPEGInterchangeFormat、
 * Strip 单段/连续多段/非连续多段、LE/BE、兜底 SOI 扫描、损坏结构不崩溃。
 * 真实 A7C ARW / 小米 DNG 样本由真机 spike 验证（任务书 §8）。
 */
class RawPreviewExtractorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---------------------------------------------------------------- JPEG 构造

    /** 最小 JPEG：SOI + APP0 + SOF0(w×h) + SOS + 熵数据(含 FF00 填充/FFD0 重启) + 填充 FF + EOI */
    private fun fakeJpeg(width: Int, height: Int, bodyBytes: Int = 96): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)                                   // SOI
        out.write(0xFF); out.write(0xE0); out.write(0x00); out.write(0x10) // APP0 len=16
        out.write(ByteArray(14) { 0x11 })
        out.write(0xFF); out.write(0xC0); out.write(0x00); out.write(0x11) // SOF0 len=17
        out.write(8); write16(out, height); write16(out, width)
        out.write(3); out.write(ByteArray(9) { 0x22 })
        out.write(0xFF); out.write(0xDA); out.write(0x00); out.write(0x0C) // SOS len=12
        out.write(ByteArray(10) { 0x33 })
        val body = ByteArray(bodyBytes) { (it % 200 + 1).toByte() }
        body[0] = 0xFF.toByte(); body[1] = 0x00                            // 字节填充
        if (bodyBytes > 4) { body[2] = 0xFF.toByte(); body[3] = 0xD0.toByte() } // 重启标记
        out.write(body)
        out.write(0xFF); out.write(0xFF); out.write(0xD9)                  // 填充 FF + EOI
        return out.toByteArray()
    }

    /** 去掉尾部 EOI 的截断 JPEG */
    private fun truncatedJpeg(width: Int, height: Int): ByteArray =
        fakeJpeg(width, height).let { it.copyOf(it.size - 3) }

    // ---------------------------------------------------------------- TIFF 构造

    private class Entry(
        val tag: Int,
        val type: Int,
        val values: LongArray,
        /** 与 values 等长；≥0 表示该值回填为 payload 偏移 */
        val payloadRefs: IntArray = IntArray(0),
        /** 与 values 等长；≥0 表示该值回填为 IFD 偏移 */
        val ifdRefs: IntArray = IntArray(0)
    )

    private class IfdSpec(val entries: List<Entry>, var next: Int? = null, var offset: Long = -1)

    /**
     * 最小 TIFF 写入器：header(8) → IFDs → 外部值区 → payload 区；
     * 支持 next 指向 IFD、SubIFDs/StripOffsets 回填 payload 偏移。
     */
    private class TiffWriter(private val le: Boolean) {
        private val ifds = ArrayList<IfdSpec>()
        private val payloads = ArrayList<ByteArray>()
        private val external = ArrayList<ByteArray>()

        fun ifd(vararg entries: Entry, next: Int? = null): Int {
            ifds += IfdSpec(entries.toList(), next)
            return ifds.size - 1
        }

        fun entry(tag: Int, vararg values: Long) = Entry(tag, TYPE_LONG, values)
        fun entryShort(tag: Int, vararg values: Long) = Entry(tag, TYPE_SHORT, values)

        /** 单值指向 payload（JPEGInterchangeFormat / 单 Strip） */
        fun entryRef(tag: Int, payloadIndex: Int) =
            Entry(tag, TYPE_LONG, LongArray(1), payloadRefs = intArrayOf(payloadIndex))

        /** 多值分别指向 payload（多 Strip 偏移） */
        fun entryRefs(tag: Int, vararg payloadIndices: Int) =
            Entry(tag, TYPE_LONG, LongArray(payloadIndices.size), payloadRefs = payloadIndices)

        /** 单值指向 IFD（SubIFDs） */
        fun entryIfd(tag: Int, ifdIndex: Int) =
            Entry(tag, TYPE_LONG, LongArray(1), ifdRefs = intArrayOf(ifdIndex))

        /** 多值分别指向 IFD（SubIFDs 多子目录） */
        fun entryIfds(tag: Int, vararg ifdIndices: Int) =
            Entry(tag, TYPE_LONG, LongArray(ifdIndices.size), ifdRefs = ifdIndices)

        fun payload(bytes: ByteArray): Int {
            payloads += bytes
            return payloads.size - 1
        }

        fun build(): ByteArray {
            // 1) IFD 偏移
            var cursor = 8L
            for (ifd in ifds) {
                ifd.offset = cursor
                cursor += 2 + 12L * ifd.entries.size + 4
            }
            // 2) 外部值区（紧随最后一个 IFD）→ payload 区
            val valueAreaStart = cursor
            var externalBytes = 0L
            for (ifd in ifds) for (e in ifd.entries) if (e.values.size > 1) {
                externalBytes += e.values.size * (if (e.type == TYPE_SHORT) 2 else 4).toLong()
            }
            cursor += externalBytes
            val payloadOffsets = LongArray(payloads.size)
            for (i in payloads.indices) {
                payloadOffsets[i] = cursor
                cursor += payloads[i].size
            }

            // 3) 序列化
            val out = ByteArrayOutputStream()
            out.write(if (le) 'I'.code else 'M'.code)
            out.write(if (le) 'I'.code else 'M'.code)
            write16(out, 42)
            write32(out, ifds[0].offset)
            var valueArea = valueAreaStart
            external.clear()
            for (ifd in ifds) {
                write16(out, ifd.entries.size)
                for (e in ifd.entries) {
                    write16(out, e.tag)
                    write16(out, e.type)
                    val typeSize = if (e.type == TYPE_SHORT) 2 else 4
                    write32(out, e.values.size.toLong())
                    val values = e.values.copyOf()
                    for (i in values.indices) {
                        if (i < e.payloadRefs.size && e.payloadRefs[i] >= 0) values[i] = payloadOffsets[e.payloadRefs[i]]
                        if (i < e.ifdRefs.size && e.ifdRefs[i] >= 0) values[i] = ifds[e.ifdRefs[i]].offset
                    }
                    val total = values.size * typeSize
                    val buf = ByteArray(if (total <= 4) 4 else total)
                    for ((i, v) in values.withIndex()) {
                        if (typeSize == 2) put16(buf, i * 2, v.toInt()) else put32(buf, i * 4, v)
                    }
                    if (total <= 4) {
                        out.write(buf)
                    } else {
                        write32(out, valueArea)
                        external += buf
                        valueArea += total
                    }
                }
                write32(out, ifd.next?.let { ifds[it].offset } ?: 0L)
            }
            external.forEach { out.write(it) }
            payloads.forEach { out.write(it) }
            return out.toByteArray()
        }

        private fun write16(out: ByteArrayOutputStream, v: Int) {
            if (le) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
            else { out.write((v shr 8) and 0xFF); out.write(v and 0xFF) }
        }

        private fun write32(out: ByteArrayOutputStream, v: Long) {
            if (le) { for (i in 0 until 4) out.write(((v shr (8 * i)) and 0xFF).toInt()) }
            else { for (i in 3 downTo 0) out.write(((v shr (8 * i)) and 0xFF).toInt()) }
        }

        private fun put16(buf: ByteArray, off: Int, v: Int) {
            if (le) { buf[off] = (v and 0xFF).toByte(); buf[off + 1] = ((v shr 8) and 0xFF).toByte() }
            else { buf[off] = ((v shr 8) and 0xFF).toByte(); buf[off + 1] = (v and 0xFF).toByte() }
        }

        private fun put32(buf: ByteArray, off: Int, v: Long) {
            if (le) { for (i in 0 until 4) buf[off + i] = ((v shr (8 * i)) and 0xFF).toByte() }
            else { for (i in 0 until 4) buf[off + i] = ((v shr (8 * (3 - i))) and 0xFF).toByte() }
        }
    }

    private fun fileOf(bytes: ByteArray, name: String = "sample"): File {
        val f = tmp.newFile(name)
        f.writeBytes(bytes)
        return f
    }

    private fun write16(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }

    // ---------------------------------------------------------------- IFD0 JPEGInterchangeFormat

    @Test
    fun `IFD0_JPEGInterchangeFormat_小端_提取预览`() {
        val jpeg = fakeJpeg(1616, 1080)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entry(0x010F, 1), t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val file = fileOf(t.build())

        val preview = RawPreviewExtractor.extract(file)!!
        assertEquals(1616, preview.width)
        assertEquals(1080, preview.height)
        assertFalse(preview.viaFallback)
        assertArrayEquals(jpeg, preview.jpeg)
        assertEquals(file.length() - jpeg.size, preview.offset)
    }

    @Test
    fun `IFD0_JPEGInterchangeFormat_大端与SHORT长度_提取预览`() {
        val jpeg = fakeJpeg(640, 480)
        val t = TiffWriter(le = false)
        val p = t.payload(jpeg)
        t.ifd(t.entryRef(TAG_JIF, p), t.entryShort(TAG_JIF_LEN, jpeg.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(640, preview.width)
        assertEquals(480, preview.height)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    @Test
    fun `返回字节以SOI开头EOI结尾`() {
        val jpeg = fakeJpeg(800, 600)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(0xFF, preview.jpeg[0].toInt() and 0xFF)
        assertEquals(0xD8, preview.jpeg[1].toInt() and 0xFF)
        assertEquals(0xFF, preview.jpeg[preview.jpeg.size - 2].toInt() and 0xFF)
        assertEquals(0xD9, preview.jpeg[preview.jpeg.size - 1].toInt() and 0xFF)
    }

    // ---------------------------------------------------------------- IFD0 Orientation 注入（真机竖拍 ARW：预览无 EXIF、IFD0 Orientation=8）

    @Test
    fun `IFD0_Orientation为8_预览无EXIF_注入最小Exif_APP1并保留原像素数据`() {
        val jpeg = fakeJpeg(1616, 1080)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryShort(0x0112, 8), t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!

        assertEquals(8, preview.orientation)
        assertEquals(jpeg.size + 36, preview.jpeg.size)                  // 4(APP1 头) + 6(Exif\0\0) + 26(TIFF)
        // SOI + APP1 + 原 JPEG 去掉 SOI 的全部内容（像素数据原样保留）
        assertEquals(0xFF, preview.jpeg[0].toInt() and 0xFF); assertEquals(0xD8, preview.jpeg[1].toInt() and 0xFF)
        assertEquals(0xFF, preview.jpeg[2].toInt() and 0xFF); assertEquals(0xE1, preview.jpeg[3].toInt() and 0xFF)
        assertEquals(0x00, preview.jpeg[4].toInt() and 0xFF); assertEquals(0x22, preview.jpeg[5].toInt() and 0xFF)
        assertEquals("Exif", String(preview.jpeg, 6, 4, Charsets.ISO_8859_1))
        assertEquals('I'.code.toByte(), preview.jpeg[12]); assertEquals('I'.code.toByte(), preview.jpeg[13])
        assertEquals(8, preview.jpeg[30].toInt())                        // Orientation 值（TIFF@18 → 绝对 30）
        assertArrayEquals(jpeg.copyOfRange(2, jpeg.size), preview.jpeg.copyOfRange(2 + 36, preview.jpeg.size))
        // 注入后仍是合法 JPEG 段序列：APP1 之后紧跟原第一个段（APP0）
        assertEquals(0xFF, preview.jpeg[38].toInt() and 0xFF); assertEquals(0xE0, preview.jpeg[39].toInt() and 0xFF)
    }

    @Test
    fun `IFD0_Orientation为1或缺失_字节原样返回不注入`() {
        val jpeg = fakeJpeg(640, 480)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryShort(0x0112, 1), t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val one = RawPreviewExtractor.extract(fileOf(t.build(), "orient_1"))!!
        assertEquals(1, one.orientation)
        assertArrayEquals(jpeg, one.jpeg)

        val t2 = TiffWriter(le = true)
        val p2 = t2.payload(jpeg)
        t2.ifd(t2.entryRef(TAG_JIF, p2), t2.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val none = RawPreviewExtractor.extract(fileOf(t2.build(), "orient_none"))!!
        assertEquals(1, none.orientation)
        assertArrayEquals(jpeg, none.jpeg)
    }

    @Test
    fun `预览已自带Exif段_不重复注入`() {
        val base = fakeJpeg(640, 480)
        // 在 SOI 后插入一个已有的 Exif APP1（长度 2+6+8：仅 TIFF 头）
        val existing = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0x00, 0x10) +
            "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0x4D, 0x4D, 0x00, 0x2A, 0, 0, 0, 8)
        val jpeg = base.copyOfRange(0, 2) + existing + base.copyOfRange(2, base.size)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryShort(0x0112, 6), t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))

        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(6, preview.orientation)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    @Test
    fun `Orientation越界值_视为1不注入`() {
        val jpeg = fakeJpeg(320, 240)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryShort(0x0112, 9), t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(1, preview.orientation)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    // ---------------------------------------------------------------- SubIFD / 后继 IFD / 多候选取最大

    @Test
    fun `SubIFD大预览胜过IFD0缩略图与IFD1单Strip缩略图`() {
        val thumb = fakeJpeg(160, 120)
        val medium = fakeJpeg(640, 480)
        val large = fakeJpeg(1616, 1080)
        val t = TiffWriter(le = true)
        val pThumb = t.payload(thumb)
        val pMedium = t.payload(medium)
        val pLarge = t.payload(large)
        // 根 IFD 必须最先创建（索引 0 = 头部指向的首个 IFD）；子/后继 IFD 用前向索引引用
        val ifd0 = t.ifd(
            t.entryRef(TAG_JIF, pThumb), t.entry(TAG_JIF_LEN, thumb.size.toLong()),
            t.entryIfd(TAG_SUB_IFDS, 2),
            next = 1
        )
        t.ifd(t.entryRef(TAG_STRIP_OFFSETS, pMedium), t.entry(TAG_STRIP_COUNTS, medium.size.toLong()))   // IFD1（后继）
        t.ifd(t.entryRef(TAG_JIF, pLarge), t.entry(TAG_JIF_LEN, large.size.toLong()))                     // SubIFD
        assertEquals(0, ifd0)
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertFalse(preview.viaFallback)
        assertEquals(1616, preview.width)
        assertEquals(1080, preview.height)
        assertArrayEquals(large, preview.jpeg)
        // payload 区起点 = 8(头) + 42(IFD0, 3 条目) + 30(IFD1) + 30(SubIFD) = 110；thumb、medium 在 large 之前
        assertEquals(110L + thumb.size + medium.size, preview.offset)
    }

    @Test
    fun `同面积候选_取字节多者`() {
        val small = fakeJpeg(160, 120, bodyBytes = 32)
        val largeShort = fakeJpeg(1616, 1080, bodyBytes = 32)
        val largeLong = fakeJpeg(1616, 1080, bodyBytes = 4096)
        val t = TiffWriter(le = true)
        val pSmall = t.payload(small)
        val pShort = t.payload(largeShort)
        val pLong = t.payload(largeLong)
        val ifd0 = t.ifd(
            t.entryRef(TAG_JIF, pSmall), t.entry(TAG_JIF_LEN, small.size.toLong()),
            t.entryIfd(TAG_SUB_IFDS, 2),
            next = 1
        )
        t.ifd(t.entryRef(TAG_JIF, pShort), t.entry(TAG_JIF_LEN, largeShort.size.toLong()))   // IFD1（后继）
        t.ifd(t.entryRef(TAG_JIF, pLong), t.entry(TAG_JIF_LEN, largeLong.size.toLong()))     // SubIFD
        assertEquals(0, ifd0)
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(1616, preview.width)
        assertArrayEquals(largeLong, preview.jpeg)
    }

    @Test
    fun `SubIFDs多值指向多个子IFD_全部遍历`() {
        val a = fakeJpeg(320, 240)
        val b = fakeJpeg(1200, 900)
        val t = TiffWriter(le = true)
        val pA = t.payload(a)
        val pB = t.payload(b)
        val root = t.ifd(t.entryIfds(TAG_SUB_IFDS, 1, 2))                                            // 索引 0：根 IFD
        t.ifd(t.entryRef(TAG_JIF, pA), t.entry(TAG_JIF_LEN, a.size.toLong()))                        // 索引 1：子 IFD A
        t.ifd(t.entryRef(TAG_JIF, pB), t.entry(TAG_JIF_LEN, b.size.toLong()))                        // 索引 2：子 IFD B
        assertEquals(0, root)
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(1200, preview.width)
        assertArrayEquals(b, preview.jpeg)
    }

    // ---------------------------------------------------------------- Strip 多段

    @Test
    fun `单Strip_按StripOffsets与ByteCounts提取`() {
        val jpeg = fakeJpeg(320, 240)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        t.ifd(t.entryRef(TAG_STRIP_OFFSETS, p), t.entry(TAG_STRIP_COUNTS, jpeg.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertFalse(preview.viaFallback)
        assertEquals(320, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    @Test
    fun `连续多Strip_按整段校验提取`() {
        val jpeg = fakeJpeg(480, 360)
        val split = 40
        val head = jpeg.copyOfRange(0, split)
        val tail = jpeg.copyOfRange(split, jpeg.size)
        val t = TiffWriter(le = true)
        val pHead = t.payload(head)
        val pTail = t.payload(tail)   // payload 连续布局 → 两 strip 相邻
        t.ifd(
            t.entryRefs(TAG_STRIP_OFFSETS, pHead, pTail),
            t.entry(TAG_STRIP_COUNTS, head.size.toLong(), tail.size.toLong())
        )
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertFalse(preview.viaFallback)
        assertEquals(480, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
        assertTrue(preview.offset > 0)
    }

    @Test
    fun `非连续多Strip_内存拼接后校验`() {
        val jpeg = fakeJpeg(480, 360)
        val split = 40
        val head = jpeg.copyOfRange(0, split)
        val tail = jpeg.copyOfRange(split, jpeg.size)
        val t = TiffWriter(le = true)
        val pHead = t.payload(head)
        t.payload(ByteArray(333) { 9 })   // 夹入垃圾 → 两 strip 不相邻
        val pTail = t.payload(tail)
        t.ifd(
            t.entryRefs(TAG_STRIP_OFFSETS, pHead, pTail),
            t.entry(TAG_STRIP_COUNTS, head.size.toLong(), tail.size.toLong())
        )
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertFalse(preview.viaFallback)
        assertEquals(480, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
        assertEquals(-1L, preview.offset)
    }

    // ---------------------------------------------------------------- 兜底 SOI 扫描

    @Test
    fun `非TIFF容器_兜底扫描找到JPEG`() {
        val jpeg = fakeJpeg(400, 300)
        val junk = ByteArray(5000) { (it % 251 + 1).toByte() }
        val preview = RawPreviewExtractor.extract(fileOf(junk + jpeg + junk))!!
        assertTrue(preview.viaFallback)
        assertEquals(400, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
        assertEquals(5000L, preview.offset)
    }

    @Test
    fun `TIFF预览条目指向垃圾_兜底扫描仍能找到真实JPEG`() {
        val jpeg = fakeJpeg(1024, 768)
        val junk = ByteArray(3000) { (it % 251 + 1).toByte() }
        val t = TiffWriter(le = true)
        val p = t.payload(junk + jpeg)   // JIF 指向 junk 起点（非 SOI）→ 条目无效
        t.ifd(t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, junk.size.toLong()))
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertTrue(preview.viaFallback)
        assertEquals(1024, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    @Test
    fun `兜底扫描_取最大尺寸JPEG`() {
        val small = fakeJpeg(160, 120)
        val large = fakeJpeg(1616, 1080)
        val junk = ByteArray(1000) { 7 }
        val preview = RawPreviewExtractor.extract(fileOf(small + junk + large + junk))!!
        assertTrue(preview.viaFallback)
        assertEquals(1616, preview.width)
        assertArrayEquals(large, preview.jpeg)
    }

    @Test
    fun `兜底扫描_跨窗口边界的大文件仍能命中`() {
        // SOI 位于第一个 4MB 窗口的最后 2 字节（本窗口因 i < n-2 跳过）→ 必须由下一窗口的 16 字节重叠捕获
        val jpeg = fakeJpeg(640, 480, bodyBytes = 200)
        val lead = ByteArray(4 * 1024 * 1024 - 2) { 5 }
        val junk = ByteArray(1000) { 6 }
        val preview = RawPreviewExtractor.extract(fileOf(lead + jpeg + junk, name = "big"))!!
        assertTrue(preview.viaFallback)
        assertEquals(640, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
        assertEquals(lead.size.toLong(), preview.offset)
    }

    // ---------------------------------------------------------------- 负样本 / 损坏结构

    @Test
    fun `JPEG无EOI_截断_不返回`() {
        val truncated = truncatedJpeg(640, 480)
        val t = TiffWriter(le = true)
        val p = t.payload(truncated)
        t.ifd(t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, truncated.size.toLong()))
        assertNull(RawPreviewExtractor.extract(fileOf(t.build())))
    }

    @Test
    fun `非RAW文本文件返回null`() {
        assertNull(RawPreviewExtractor.extract(fileOf("hello world, not a raw".toByteArray())))
    }

    @Test
    fun `空文件与过小文件返回null`() {
        assertNull(RawPreviewExtractor.extract(fileOf(ByteArray(0), name = "empty")))
        assertNull(RawPreviewExtractor.extract(fileOf(byteArrayOf(1, 2, 3), name = "tiny")))
    }

    @Test
    fun `损坏IFD计数_返回null不崩溃`() {
        // 头部合法 + IFD 计数 0xFFFF（超限）→ 解析放弃 → 兜底无 JPEG → null
        val header = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00,
            0xFF.toByte(), 0xFF.toByte()
        )
        assertNull(RawPreviewExtractor.extract(fileOf(header + ByteArray(100))))
    }

    @Test
    fun `IFD引用成环_不崩溃且仍取到预览`() {
        val jpeg = fakeJpeg(200, 200)
        val t = TiffWriter(le = true)
        val p = t.payload(jpeg)
        val ifd0 = t.ifd(t.entryRef(TAG_JIF, p), t.entry(TAG_JIF_LEN, jpeg.size.toLong()), next = 1)
        t.ifd(t.entryIfd(TAG_SUB_IFDS, ifd0), next = ifd0)   // ifd1：SubIFDs 指回 IFD0、next 也指回 → visited 防护
        val preview = RawPreviewExtractor.extract(fileOf(t.build()))!!
        assertEquals(200, preview.width)
        assertArrayEquals(jpeg, preview.jpeg)
    }

    @Test
    fun `IFD字段值偏移越界_不崩溃`() {
        val t = TiffWriter(le = true)
        val ifd0 = t.ifd(t.entry(0x010F, 1, 2, 3, 4))   // 外部值区
        t.ifd(t.entryIfd(TAG_SUB_IFDS, ifd0))
        val bytes = t.build()
        // 把 IFD0 第一个条目的值偏移改成一个越界值（指向文件末尾之外）
        val ifd0Offset = 8
        bytes[ifd0Offset + 2 + 8] = 0x7F
        bytes[ifd0Offset + 2 + 9] = 0x7F
        bytes[ifd0Offset + 2 + 10] = 0x7F
        bytes[ifd0Offset + 2 + 11] = 0x7F
        // 无任何 JPEG → null，且不抛异常
        assertNull(RawPreviewExtractor.extract(fileOf(bytes)))
    }

    @Test
    fun `文件不存在返回null`() {
        assertNull(RawPreviewExtractor.extract(File(tmp.root, "nope.arw")))
    }

    @Test
    fun `directory返回null`() {
        assertNull(RawPreviewExtractor.extract(tmp.root))
    }
}
