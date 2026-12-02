package com.chenxiao.myphoto.media.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/** MP4 顶层 box 链裁尾（live FTAIL 提取时去掉尾部 GainMap 等非视频数据） */
class Mp4BoxesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun box(type: String, payload: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val size = 8 + payload
        out.write((size shr 24) and 0xFF); out.write((size shr 16) and 0xFF)
        out.write((size shr 8) and 0xFF); out.write(size and 0xFF)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(ByteArray(payload) { 1 })
        return out.toByteArray()
    }

    private var fileSeq = 0
    private fun file(bytes: ByteArray): File = tmp.newFile("m${fileSeq++}.mp4").apply { writeBytes(bytes) }

    @Test
    fun `合法box链_累计到链尾`() {
        val ftyp = box("ftyp", 16)      // 24
        val free = box("free", 0)       // 8
        val mdat = box("mdat", 100)     // 108
        val f = file(ftyp + free + mdat)
        assertEquals(140L, Mp4Boxes.chainLength(f, 0, f.length()))
    }

    @Test
    fun `尾部垃圾_在垃圾前截断`() {
        val ftyp = box("ftyp", 16)
        val mdat = box("mdat", 50)      // 58
        val junk = ByteArray(4096) { 0x55 }
        val f = file(ftyp + mdat + junk)
        assertEquals(82L, Mp4Boxes.chainLength(f, 0, f.length()))
    }

    @Test
    fun `起点偏移_JPEG在前`() {
        val jpeg = ByteArray(1000) { 0xFF.toByte() }
        val ftyp = box("ftyp", 16)
        val mdat = box("mdat", 64)
        val f = file(jpeg + ftyp + mdat)
        assertEquals(96L, Mp4Boxes.chainLength(f, 1000, f.length()))
    }

    @Test
    fun `largesize_64位长度`() {
        val out = ByteArrayOutputStream()
        out.write(0); out.write(0); out.write(0); out.write(1)            // size=1 → largesize
        out.write("mdat".toByteArray())
        val large = 40L
        for (i in 7 downTo 0) out.write(((large shr (8 * i)) and 0xFF).toInt())
        out.write(ByteArray((large - 16).toInt()) { 2 })
        val ftyp = box("ftyp", 16)
        val f = file(ftyp + out.toByteArray())
        assertEquals(24L + large, Mp4Boxes.chainLength(f, 0, f.length()))
    }

    @Test
    fun `size为0_延伸到limit`() {
        val ftyp = box("ftyp", 16)
        val zero = byteArrayOf(0, 0, 0, 0) + "mdat".toByteArray() + ByteArray(32) { 3 }
        val f = file(ftyp + zero)
        assertEquals(f.length(), Mp4Boxes.chainLength(f, 0, f.length()))
    }

    @Test
    fun `首个box不合法_返回null`() {
        val junk = ByteArray(64) { 0x7F }
        assertNull(Mp4Boxes.chainLength(file(junk), 0, 64))
        assertNull(Mp4Boxes.chainLength(file(junk), -1, 64))
        assertNull(Mp4Boxes.chainLength(file(junk), 60, 64))
    }

    @Test
    fun `box类型含非字母数字_截断`() {
        val ftyp = box("ftyp", 16)
        val bad = box("m@at", 8)   // 非法类型 → 链在此终止
        val f = file(ftyp + bad)
        assertEquals(24L, Mp4Boxes.chainLength(f, 0, f.length()))
    }

    @Test
    fun `RAF重载_与文件重载一致`() {
        val ftyp = box("ftyp", 16)
        val mdat = box("mdat", 8)
        val f = file(ByteArray(500) { 9 } + ftyp + mdat)
        RandomAccessFile(f, "r").use { raf ->
            assertEquals(40L, Mp4Boxes.chainLength(raf, 500, raf.length()))
        }
    }
}
