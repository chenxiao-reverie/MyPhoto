package com.chenxiao.myphoto.media.live

import com.chenxiao.myphoto.data.db.LiveFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * live 四级识别（方案书 §16.3，任务书 §4 测试基线）。
 * 构造样本验证各级；真实小米样本由 M3-T2 spike 真机验证（R1 触发点）。
 */
class MotionPhotoParserTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeBytes(content: ByteArray): File {
        val f = tmp.newFile()
        f.writeBytes(content)
        return f
    }

    // ---- 级 1：XMP GCamera MotionPhoto Container ----

    @Test
    fun `级1_XMP_Container命中_末尾倒推offset`() {
        val videoLen = 300 * 1024
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/">
              <GCamera:MotionPhoto>1</GCamera:MotionPhoto>
              <GCamera:MotionPhotoPresentationTimestamp>1</GCamera:MotionPhotoPresentationTimestamp>
              <Container:Directory>
                <rdf:Bag>
                  <rdf:li>
                    <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/>
                    <Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="$videoLen"/>
                  </rdf:li>
                </rdf:Bag>
              </Container:Directory>
            </rdf:Description>
            </x:xmpmeta>
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)
        val junk = ByteArray(200 * 1024) { 'K'.code.toByte() }
        val video = ByteArray(videoLen) { 0x0F }
        val file = writeBytes(xmp + junk + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.GCAMERA_CONTAINER, info!!.format)
        assertEquals(videoLen.toLong(), info.length)
        assertEquals(file.length() - videoLen, info.offset)
        // 起点应恰好落在视频数据上
        assertEquals(0x0F, file.inputStream().use { it.skip(info.offset); it.read() })
    }

    @Test
    fun `级1_MotionPhoto为0不命中`() {
        val xmp = """<GCamera:MotionPhoto>0</GCamera:MotionPhoto>""".toByteArray()
        val junk = ByteArray(1024) { 'J'.code.toByte() }
        val file = writeBytes(xmp + junk)
        assertNull(MotionPhotoParser.parse(file))
    }

    // ---- 级 2：XMP MicroVideo Offset ----

    @Test
    fun `级2_MicroVideoOffset命中`() {
        val videoLen = 150 * 1024
        val xmp = """
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/">
              <GCamera:MicroVideoVersion>1</GCamera:MicroVideoVersion>
              <GCamera:MicroVideoOffset>$videoLen</GCamera:MicroVideoOffset>
            </rdf:Description>
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)
        val junk = ByteArray(100 * 1024) { 'K'.code.toByte() }
        val video = ByteArray(videoLen) { 0x1E }
        val file = writeBytes(xmp + junk + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.MICROVIDEO, info!!.format)
        assertEquals(file.length() - videoLen, info.offset)
        assertEquals(videoLen.toLong(), info.length)
    }

    // ---- 级 3：三星 SEF 尾标 ----

    @Test
    fun `级3_SEF尾标命中`() {
        val videoLen = 102400
        val video = ByteArray(videoLen) { 0x2D }
        val sefh = "SEFH".toByteArray(Charsets.ISO_8859_1)
        val lenLe = byteArrayOf(
            (videoLen and 0xFF).toByte(),
            ((videoLen shr 8) and 0xFF).toByte(),
            ((videoLen shr 16) and 0xFF).toByte(),
            ((videoLen shr 24) and 0xFF).toByte()
        )
        val tail = "SEFT".toByteArray(Charsets.ISO_8859_1)
        val file = writeBytes(video + sefh + lenLe + tail)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.SEF, info!!.format)
        assertEquals(0L, info.offset)          // 视频从文件头开始
        assertEquals(videoLen.toLong(), info.length)
    }

    // ---- 级 4：FFD9 后 ftyp 兜底 ----

    @Test
    fun `级4_ftail兜底命中`() {
        val jpeg = ByteArray(1000) { 'J'.code.toByte() }
        val ftypBox = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,               // box size
            0x66, 0x74, 0x79, 0x70,               // "ftyp"
            0x69, 0x73, 0x6F, 0x6D,               // "isom"
            0x00, 0x00, 0x02, 0x00,               // minor version
            0x69, 0x73, 0x6F, 0x6D,               // compatible
            0x6D, 0x70, 0x34, 0x31
        )
        val file = writeBytes(jpeg + ftypBox)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.FTAIL, info!!.format)
        assertEquals(1000L, info.offset)          // ftyp 前 4 字节 = mp4 起点
        assertEquals(file.length() - 1000, info.length)
    }

    // ---- 负样本 ----

    @Test
    fun `普通JPEG不识别`() {
        val file = writeBytes(ByteArray(64 * 1024) { 'J'.code.toByte() })
        assertNull(MotionPhotoParser.parse(file))
    }

    @Test
    fun `空文件不识别_不崩溃`() {
        val file = writeBytes(ByteArray(0))
        assertNull(MotionPhotoParser.parse(file))
    }

    @Test
    fun `文件不存在不崩溃`() {
        assertNull(MotionPhotoParser.parse(File(tmp.root, "nope.jpg")))
    }
}
