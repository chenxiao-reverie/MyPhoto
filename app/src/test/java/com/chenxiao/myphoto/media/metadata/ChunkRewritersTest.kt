package com.chenxiao.myphoto.media.metadata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * PngChunkRewriter / WebpChunkRewriter 单测（M7-T1 DoD）：
 * 白名单过滤（保留段原样、去除段消失）、长度字段重算（WebP RIFF 总长）、畸形防御不崩溃。
 */
class ChunkRewritersTest {

    // ---------------------------------------------------------------- PNG

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val len = data.size
        val out = ByteArrayOutputStream()
        out.write((len shr 24) and 0xFF); out.write((len shr 16) and 0xFF)
        out.write((len shr 8) and 0xFF); out.write(len and 0xFF)
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(0x11); out.write(0x22); out.write(0x33); out.write(0x44)   // CRC 占位（内容未变，原样保留）
        return out.toByteArray()
    }

    private fun pngSignature() = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    private fun dirtyPng(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(pngSignature())
        out.write(pngChunk("IHDR", ByteArray(13) { 0x01 }))
        out.write(pngChunk("tEXt", "Comment=hello".toByteArray()))
        out.write(pngChunk("eXIf", ByteArray(20) { 0x5A }))
        out.write(pngChunk("iTXt", "XML:com.adobe.xmp".toByteArray()))
        out.write(pngChunk("IDAT", ByteArray(32) { 0x77 }))
        out.write(pngChunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    @Test
    fun `PNG_净化_去文本与eXIf_保留结构块_IDAT逐字节一致`() {
        val source = dirtyPng()
        val r = PngChunkRewriter.rewrite(source)

        assertEquals(listOf("tEXt", "eXIf", "iTXt"), r.droppedTypes)

        // 保留块顺序与内容：IHDR / IDAT / IEND
        val kept = extractPngChunks(r.bytes).map { it.type }
        assertEquals(listOf("IHDR", "IDAT", "IEND"), kept)
        // IDAT 数据逐字节一致
        val idat = extractPngChunks(r.bytes).first { it.type == "IDAT" }
        assertArrayEquals(ByteArray(32) { 0x77 }, idat.data)
        // 去除的 payload 不在产物中
        assertFalse(String(r.bytes, Charsets.ISO_8859_1).contains("Comment=hello"))
        assertFalse(String(r.bytes, Charsets.ISO_8859_1).contains("XML:com.adobe.xmp"))
        // 签名保留
        assertArrayEquals(pngSignature(), r.bytes.copyOfRange(0, 8))
    }

    @Test
    fun `PNG_无污染块_原样输出`() {
        val out = ByteArrayOutputStream()
        out.write(pngSignature())
        out.write(pngChunk("IHDR", ByteArray(13)))
        out.write(pngChunk("IDAT", ByteArray(16) { 0x33 }))
        out.write(pngChunk("IEND", ByteArray(0)))
        val source = out.toByteArray()
        val r = PngChunkRewriter.rewrite(source)
        assertEquals(emptyList<String>(), r.droppedTypes)
        assertArrayEquals(source, r.bytes)
    }

    @Test
    fun `PNG_净化_保留iCCP去除_sBIT_eXIf_tEXt`() {
        // 真机回归（2026-12-02）：小米相机 PNG 含 iCCP(299B)+sBIT，原白名单误删 iCCP → 显示偏色风险。
        // iCCP 与 JPEG APP2(ICC)/WebP ICCP 同口径保留（AC13「ICC 在」跨格式一致）；
        // sBIT 不在方案书 §16.9 PNG 白名单，按「其余未知 chunk 去除」口径处理（仅位深提示，非元数据）。
        val out = ByteArrayOutputStream()
        out.write(pngSignature())
        out.write(pngChunk("IHDR", ByteArray(13) { 0x01 }))
        out.write(pngChunk("sBIT", ByteArray(4) { 0x08 }))
        out.write(pngChunk("iCCP", "ICCProfile".toByteArray(Charsets.US_ASCII)))
        out.write(pngChunk("eXIf", ByteArray(20) { 0x5A }))
        out.write(pngChunk("tEXt", "Comment=hello".toByteArray()))
        out.write(pngChunk("IDAT", ByteArray(32) { 0x77 }))
        out.write(pngChunk("IEND", ByteArray(0)))
        val r = PngChunkRewriter.rewrite(out.toByteArray())

        assertEquals(listOf("sBIT", "eXIf", "tEXt"), r.droppedTypes)
        val kept = extractPngChunks(r.bytes).map { it.type }
        assertEquals(listOf("IHDR", "iCCP", "IDAT", "IEND"), kept)
        // iCCP 数据逐字节保留（偏色防御）
        val icc = extractPngChunks(r.bytes).first { it.type == "iCCP" }
        assertArrayEquals("ICCProfile".toByteArray(Charsets.US_ASCII), icc.data)
    }

    @Test(expected = PngChunkRewriter.MalformedPngException::class)
    fun `PNG_畸形_非PNG签名`() {
        PngChunkRewriter.rewrite("not a png".toByteArray())
    }

    @Test(expected = PngChunkRewriter.MalformedPngException::class)
    fun `PNG_畸形_缺IEND`() {
        val out = ByteArrayOutputStream()
        out.write(pngSignature())
        out.write(pngChunk("IHDR", ByteArray(13)))
        PngChunkRewriter.rewrite(out.toByteArray())
    }

    @Test(expected = PngChunkRewriter.MalformedPngException::class)
    fun `PNG_畸形_长度越界`() {
        val out = ByteArrayOutputStream()
        out.write(pngSignature())
        // IHDR 声明 0x7FFFFFFF 长度
        out.write(byteArrayOf(0x7F.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        out.write("IHDR".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(8))
        PngChunkRewriter.rewrite(out.toByteArray())
    }

    // ---------------------------------------------------------------- WebP

    private fun webpFile(vararg chunks: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.US_ASCII))
        chunks.forEach { body.write(it) }
        val riffLen = 4 + body.size()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(intLe(riffLen))
        out.write(body.toByteArray())
        return out.toByteArray()
    }

    private fun webpChunk(type: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(intLe(data.size))
        out.write(data)
        if (data.size % 2 == 1) out.write(0)   // 奇数补 padding
        return out.toByteArray()
    }

    private fun intLe(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(),
        (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte()
    )

    private fun dirtyWebp(): ByteArray {
        val imageData = ByteArray(64) { (it % 200 + 1).toByte() }
        return webpFile(
            webpChunk("VP8X", ByteArray(10) { 0x11 }),
            webpChunk("EXIF", ByteArray(40) { 0x5A }),      // 去除
            webpChunk("XMP ", "<x:xmpmeta>".toByteArray()),   // 去除
            webpChunk("ICCP", ByteArray(16) { 0x5B }),       // 保留
            webpChunk("VP8 ", imageData),                    // 保留（奇偶偶）
            webpChunk("ALPH", ByteArray(3) { 0x66 })         // 保留（奇数长度测 padding）
        )
    }

    @Test
    fun `WebP_净化_去EXIF_XMP_保留图像与ICC_重算RIFF总长`() {
        val source = dirtyWebp()
        val r = WebpChunkRewriter.rewrite(source)

        assertEquals(listOf("EXIF", "XMP "), r.droppedTypes)

        // 头部
        assertEquals("RIFF", String(r.bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(r.bytes, 8, 4, Charsets.US_ASCII))
        // RIFF 总长重算 = 文件大小 - 8
        val riffLen = (r.bytes[4].toInt() and 0xFF) or ((r.bytes[5].toInt() and 0xFF) shl 8) or
            ((r.bytes[6].toInt() and 0xFF) shl 16) or ((r.bytes[7].toInt() and 0xFF) shl 24)
        assertEquals(r.bytes.size - 8, riffLen)
        // 保留 chunk 类型序列
        val kept = extractWebpChunks(r.bytes).map { it.type }
        assertEquals(listOf("VP8X", "ICCP", "VP8 ", "ALPH"), kept)
        // VP8 图像数据逐字节一致
        val vp8 = extractWebpChunks(r.bytes).first { it.type == "VP8 " }
        assertArrayEquals(ByteArray(64) { (it % 200 + 1).toByte() }, vp8.data)
        // ICCP 保留
        val iccp = extractWebpChunks(r.bytes).first { it.type == "ICCP" }
        assertArrayEquals(ByteArray(16) { 0x5B }, iccp.data)
        // 去除项 payload 不在产物
        assertFalse(String(r.bytes, Charsets.ISO_8859_1).contains("<x:xmpmeta>"))
    }

    @Test(expected = WebpChunkRewriter.MalformedWebpException::class)
    fun `WebP_畸形_非RIFF头`() {
        WebpChunkRewriter.rewrite("NOTRIFF....".toByteArray())
    }

    @Test(expected = WebpChunkRewriter.MalformedWebpException::class)
    fun `WebP_畸形_无图像数据chunk`() {
        WebpChunkRewriter.rewrite(webpFile(webpChunk("EXIF", ByteArray(10))))
    }

    @Test(expected = WebpChunkRewriter.MalformedWebpException::class)
    fun `WebP_畸形_长度越界`() {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(intLe(1000))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write("VP8 ".toByteArray(Charsets.US_ASCII))
        out.write(intLe(0x7FFFFFFF))   // 越界长度
        out.write(ByteArray(8))
        WebpChunkRewriter.rewrite(out.toByteArray())
    }

    // ---------------------------------------------------------------- 提取工具

    private data class PngChunkInfo(val type: String, val data: ByteArray)

    private fun extractPngChunks(bytes: ByteArray): List<PngChunkInfo> {
        val out = ArrayList<PngChunkInfo>()
        var pos = 8L
        while (pos + 8 <= bytes.size) {
            val len = ((bytes[pos.toInt()].toInt() and 0xFF) shl 24) or
                ((bytes[pos.toInt() + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos.toInt() + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos.toInt() + 3].toInt() and 0xFF)
            val type = String(bytes, pos.toInt() + 4, 4, Charsets.US_ASCII)
            val data = bytes.copyOfRange(pos.toInt() + 8, pos.toInt() + 8 + len)
            out += PngChunkInfo(type, data)
            pos += 12 + len
        }
        return out
    }

    private data class WebpChunkInfo(val type: String, val data: ByteArray)

    private fun extractWebpChunks(bytes: ByteArray): List<WebpChunkInfo> {
        val out = ArrayList<WebpChunkInfo>()
        var pos = 12L
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos.toInt(), 4, Charsets.US_ASCII)
            val len = (bytes[pos.toInt() + 4].toInt() and 0xFF) or
                ((bytes[pos.toInt() + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos.toInt() + 6].toInt() and 0xFF) shl 16) or
                ((bytes[pos.toInt() + 7].toInt() and 0xFF) shl 24)
            val data = bytes.copyOfRange(pos.toInt() + 8, pos.toInt() + 8 + len.toInt())
            out += WebpChunkInfo(type, data)
            pos += 8 + len + (len and 1)
        }
        return out
    }
}
