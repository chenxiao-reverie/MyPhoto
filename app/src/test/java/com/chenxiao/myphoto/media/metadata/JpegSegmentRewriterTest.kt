package com.chenxiao.myphoto.media.metadata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JpegSegmentRewriter 单测（任务书 §4 测试基线，M7-T1 DoD）：
 * 合成污染样本（EXIF/XMP/COM/APP13/APP14/ICC/APP0/DQT/SOF/SOS+像素/EOI）→
 * 断言：保留段原样、去除段消失、EXIF APP1 替换、像素段逐字节一致、畸形不崩溃不产坏文件。
 */
class JpegSegmentRewriterTest {

    // ---------------------------------------------------------------- 构造器

    private fun seg(marker: Int, payload: ByteArray): ByteArray {
        val len = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte()) + payload
    }

    private fun soi() = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private fun eoi() = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun app0Jfif() = seg(0xE0, byteArrayOf(
        'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0,
        1, 1, 0, 0, 0, 1, 0, 1, 0, 0
    ))

    private fun app2Icc() = seg(0xE2, ByteArray(32) { 0x5A })   // ICC 色彩配置（保留）

    private fun app1Exif(tiffBytes: ByteArray) =
        seg(0xE1, byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(),
            'f'.code.toByte(), 0, 0) + tiffBytes)

    private fun app1Xmp(text: String = "http://ns.adobe.com/xap/1.0/<x:xmpmeta>") =
        seg(0xE1, text.toByteArray(Charsets.ISO_8859_1))

    private fun app1GCameraXmp() = seg(0xE1,
        "http://ns.google.com/photos/1.0/camera/ GCamera:MotionPhoto=1".toByteArray(Charsets.ISO_8859_1))

    private fun app13Iptc() = seg(0xED, "Photoshop 3.0 IPTC".toByteArray(Charsets.ISO_8859_1))

    private fun app14Adobe() = seg(0xEE, ByteArray(12) { 0x41 })

    private fun com(text: String = "written by some editor") = seg(0xFE, text.toByteArray(Charsets.ISO_8859_1))

    private fun dqt() = seg(0xDB, ByteArray(67) { (it and 0xFF).toByte() })

    private fun sof0(w: Int, h: Int) = seg(0xC0, byteArrayOf(
        8, (h shr 8).toByte(), h.toByte(), (w shr 8).toByte(), w.toByte(), 3
    ) + ByteArray(9) { 0x11 })

    private fun dht() = seg(0xC4, ByteArray(30) { 0x22 })

    /** SOS 头 + 熵编码数据（含 FF00 字节填充 / FFD2 重启标记）+ EOI。
     * 注意：真实 JPEG 熵区中 FF 后只合法出现 00（填充）/D0-D7（重启）/D9（EOI），
     * 样本不构造「孤立 FF + EOI」形态（scanToEoi 与像素提取工具对该边界语义不一致）。 */
    private fun sosAndPixels(pixelBytes: Int = 128): Pair<ByteArray, ByteArray> {
        val sosHeader = seg(0xDA, ByteArray(10) { 0x33 })
        val body = ByteArray(pixelBytes) { (it % 251 + 1).toByte() }
        body[0] = 0xFF.toByte(); body[1] = 0x00                       // 字节填充
        body[2] = 0xFF.toByte(); body[3] = 0xD2.toByte()              // 重启标记 RST2
        val pixels = sosHeader + body + eoi()
        return pixels to body
    }

    /** 污染样本：SOI + APP0 + EXIF APP1 + XMP APP1 + APP2(ICC) + APP13 + APP14 + COM + DQT + SOF + DHT + SOS/像素/EOI */
    private fun dirtyJpeg(
        tiffBytes: ByteArray = miniTiff(),
        withXmp: Boolean = true,
        withIptc: Boolean = true,
        withAdobe: Boolean = true,
        withCom: Boolean = true,
        withIcc: Boolean = true
    ): ByteArray {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi())
        out.writeAll(app0Jfif())
        out.writeAll(app1Exif(tiffBytes))
        if (withXmp) out.writeAll(app1Xmp())
        if (withIcc) out.writeAll(app2Icc())
        if (withIptc) out.writeAll(app13Iptc())
        if (withAdobe) out.writeAll(app14Adobe())
        if (withCom) out.writeAll(com())
        out.writeAll(dqt())
        out.writeAll(sof0(64, 48))
        out.writeAll(dht())
        out.writeAll(sosAndPixels().first)
        return out.toByteArray()
    }

    /** 最小 TIFF：小端、Magic 42、IFD0 一条 Make 条目（ExifRebuilder 不参与，纯字节构造） */
    private fun miniTiff(): ByteArray {
        val out = ByteArrayOutputStream2()
        out.write('I'.code); out.write('I'.code)
        out.write(0x2A); out.write(0)
        out.write(8); out.write(0); out.write(0); out.write(0)   // IFD0 @8
        out.write(1); out.write(0)                                // 1 条目
        out.write(0x0F); out.write(0x01)                          // Make
        out.write(2); out.write(0)                                // ASCII
        out.write(6); out.write(0); out.write(0); out.write(0)    // count=6
        // 值 >4 字节 → 外存区（偏移 26）
        out.write(26); out.write(0); out.write(0); out.write(0)
        out.write(0); out.write(0); out.write(0); out.write(0)    // next IFD=0
        out.writeAll("Sony\u0000".toByteArray(Charsets.US_ASCII))    // 值区 @26
        return out.toByteArray()
    }

    private class ByteArrayOutputStream2 : java.io.ByteArrayOutputStream() {
        fun writeAll(b: ByteArray) { write(b, 0, b.size) }
    }

    // ---------------------------------------------------------------- 用例

    @Test
    fun `净化_去除XMP_IPTC_Adobe_COM_保留结构段与ICC`() {
        val source = dirtyJpeg()
        val r = JpegSegmentRewriter.rewrite(source, exifReplacement = null)

        // 像素段逐字节一致（AC13 核心）
        assertArrayEquals(sosAndPixels().second, extractPixels(r.bytes))

        // 结构段保留：SOI/APP0/DQT/SOF/DHT/SOS/EOI
        assertTrue(r.bytes[0] == 0xFF.toByte() && r.bytes[1] == 0xD8.toByte())
        assertTrue(containsMarker(r.bytes, 0xE0))     // APP0 JFIF
        assertTrue(containsMarker(r.bytes, 0xDB))     // DQT
        assertTrue(containsMarker(r.bytes, 0xC0))     // SOF0
        assertTrue(containsMarker(r.bytes, 0xC4))     // DHT
        assertTrue(containsMarker(r.bytes, 0xDA))     // SOS
        // ICC APP2 保留
        assertTrue(containsSegment(r.bytes, 0xE2, ByteArray(32) { 0x5A }))
        // 去除项消失：XMP APP1 / APP13 / APP14 / COM
        assertFalse(containsPayload(r.bytes, "xap/1.0".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(containsPayload(r.bytes, "IPTC".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(containsSegment(r.bytes, 0xED, ByteArray(0)))
        assertFalse(containsSegment(r.bytes, 0xEE, ByteArray(0)))
        assertFalse(containsSegment(r.bytes, 0xFE, ByteArray(0)))
        // EXIF APP1（无替换载荷）被去除
        assertFalse(JpegSegmentRewriter.hasExifApp1(r.bytes))
        // 原文件有 EXIF APP1
        assertTrue(JpegSegmentRewriter.hasExifApp1(source))
    }

    @Test
    fun `净化_EXIF替换_长度重算且内容一致`() {
        val source = dirtyJpeg()
        val newTiff = byteArrayOf(
            'I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0, 8, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0   // 空 IFD0（count=0 + next=0）
        )
        // 契约：exifReplacement = 含 "Exif\0\0" 前缀的完整 APP1 载荷（ExifRebuilder.rebuild 输出形态）
        val fullPayload = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(),
            'f'.code.toByte(), 0, 0) + newTiff
        val r = JpegSegmentRewriter.rewrite(source, exifReplacement = fullPayload)

        // 产物含 EXIF APP1 且载荷 = "Exif\0\0" + newTiff
        val pos = indexOfExifApp1(r.bytes)
        assertTrue("应保留重建的 EXIF APP1", pos >= 0)
        val segLen = ((r.bytes[pos + 2].toInt() and 0xFF) shl 8) or (r.bytes[pos + 3].toInt() and 0xFF)
        assertEquals(2 + 6 + newTiff.size, segLen)
        val payload = r.bytes.copyOfRange(pos + 4, pos + 4 + 6 + newTiff.size)
        assertArrayEquals(fullPayload, payload)
        // 像素仍然逐字节一致
        assertArrayEquals(sosAndPixels().second, extractPixels(r.bytes))
    }

    @Test
    fun `净化_live保留GCameraXMP与像素`() {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi())
        out.writeAll(app0Jfif())
        out.writeAll(app1GCameraXmp())
        out.writeAll(app1Xmp())          // 普通 XMP 去除
        out.writeAll(com())
        out.writeAll(dqt())
        out.writeAll(sof0(32, 32))
        out.writeAll(dht())
        val (pixels, body) = sosAndPixels(64)
        out.writeAll(pixels)
        val source = out.toByteArray()

        val r = JpegSegmentRewriter.rewrite(source, keepLiveXmp = true)

        // GCamera XMP 保留
        assertTrue(containsPayload(r.bytes, "GCamera:".toByteArray(Charsets.ISO_8859_1)))
        // 普通 XMP 去除
        assertFalse(containsPayload(r.bytes, "xap/1.0".toByteArray(Charsets.ISO_8859_1)))
        // COM 去除
        assertFalse(containsSegment(r.bytes, 0xFE, ByteArray(0)))
        // 像素一致
        assertArrayEquals(body, extractPixels(r.bytes))
    }

    @Test
    fun `净化_不含EXIF的文件_replacement被忽略`() {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi())
        out.writeAll(app0Jfif())
        out.writeAll(dqt())
        out.writeAll(sof0(8, 8))
        out.writeAll(dht())
        out.writeAll(sosAndPixels(16).first)
        val source = out.toByteArray()

        val r = JpegSegmentRewriter.rewrite(source, exifReplacement = byteArrayOf(1, 2, 3, 4))
        assertFalse(JpegSegmentRewriter.hasExifApp1(r.bytes))
        assertArrayEquals(sosAndPixels(16).second, extractPixels(r.bytes))
    }

    // ---- 畸形防御（DoD：不崩溃、不产坏文件）----

    @Test(expected = JpegSegmentRewriter.MalformedJpegException::class)
    fun `畸形_非SOI开头`() {
        JpegSegmentRewriter.rewrite(byteArrayOf(0x00, 0x01, 0x02, 0x03))
    }

    @Test(expected = JpegSegmentRewriter.MalformedJpegException::class)
    fun `畸形_无SOS`() {
        JpegSegmentRewriter.rewrite(soi() + app0Jfif() + eoi())
    }

    @Test(expected = JpegSegmentRewriter.MalformedJpegException::class)
    fun `畸形_无EOI`() {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi()); out.writeAll(dqt()); out.writeAll(sof0(8, 8)); out.writeAll(dht())
        out.writeAll(seg(0xDA, ByteArray(10) { 0x33 }))
        out.writeAll(ByteArray(16) { 0x77 })   // 熵数据但无 EOI
        JpegSegmentRewriter.rewrite(out.toByteArray())
    }

    @Test(expected = JpegSegmentRewriter.MalformedJpegException::class)
    fun `畸形_段长度越界`() {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi())
        // APP0 声明长度 0x7FFF 但文件很短
        out.writeAll(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0x7F, 0xFF.toByte()))
        out.writeAll(ByteArray(8))
        JpegSegmentRewriter.rewrite(out.toByteArray())
    }

    @Test(expected = JpegSegmentRewriter.MalformedJpegException::class)
    fun `畸形_SOS前假EOI`() {
        val out = ByteArrayOutputStream2()
        out.writeAll(soi())
        out.writeAll(eoi())          // 假 EOI（SOS 前）
        out.writeAll(dqt())
        JpegSegmentRewriter.rewrite(out.toByteArray())
    }

    // ---------------------------------------------------------------- 工具

    /** 提取像素段（SOS 头之后至 EOI 之前，跳过 FF00/RST） */
    private fun extractPixels(bytes: ByteArray): ByteArray {
        var pos = 2
        while (pos + 1 < bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) throw IllegalStateException("期待 FF @$pos")
            val marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA) {
                val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
                val start = pos + 2 + segLen
                // 扫描 EOI
                var i = start
                var prevFf = false
                while (i < bytes.size) {
                    val b = bytes[i].toInt() and 0xFF
                    if (prevFf && b == 0xD9) {
                        return bytes.copyOfRange(start, i - 1)
                    }
                    prevFf = b == 0xFF
                    i++
                }
                throw IllegalStateException("无 EOI")
            }
            if (marker == 0xD9) break
            if (marker == 0xFF) { pos += 1; continue }
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            pos += 2 + segLen
        }
        throw IllegalStateException("无 SOS")
    }

    private fun containsMarker(bytes: ByteArray, marker: Int): Boolean {
        var i = 0
        while (i + 1 < bytes.size) {
            if (bytes[i] == 0xFF.toByte() && (bytes[i + 1].toInt() and 0xFF) == marker) return true
            i++
        }
        return false
    }

    /** 产物中是否存在指定 marker 的段（含 payload 内容匹配时传非空 expectedPayload） */
    private fun containsSegment(bytes: ByteArray, marker: Int, expectedPayload: ByteArray): Boolean {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) return false
            val m = bytes[pos + 1].toInt() and 0xFF
            if (m == 0xDA) return false   // 到 SOS 为止
            if (m == 0xFF) { pos += 1; continue }
            if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { pos += 2; continue }
            val len = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (m == marker) {
                if (expectedPayload.isEmpty()) return true
                val payload = bytes.copyOfRange(pos + 4, pos + 2 + len)
                if (payload.contentEquals(expectedPayload)) return true
            }
            pos += 2 + len
        }
        return false
    }

    private fun containsPayload(bytes: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..bytes.size - needle.size) {
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun indexOfExifApp1(bytes: ByteArray): Int {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) return -1
            val m = bytes[pos + 1].toInt() and 0xFF
            if (m == 0xDA || m == 0xD9) return -1
            if (m == 0xFF) { pos += 1; continue }
            if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { pos += 2; continue }
            val len = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (m == 0xE1) {
                val payload = bytes.copyOfRange(pos + 4, (pos + 2 + len).coerceAtMost(bytes.size).toInt())
                if (payload.size >= 6 && payload.copyOfRange(0, 6).contentEquals(
                        byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(),
                            'f'.code.toByte(), 0, 0))) return pos
            }
            pos += 2 + len
        }
        return -1
    }
}
