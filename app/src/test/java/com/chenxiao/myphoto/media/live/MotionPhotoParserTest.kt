package com.chenxiao.myphoto.media.live

import com.chenxiao.myphoto.data.db.LiveFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * live 四级识别（方案书 §16.3，任务书 §4 测试基线；M3-T2 spike）。
 * 构造样本覆盖：XMP Container（属性/元素形式、Primary 带 Length、GainMap 尾段 R1）、MicroVideoOffset、
 * 三星 SEF、ftyp 兜底（含 >1MB 视频）、负样本。
 * 真实小米样本由 [LiveSamplesSpikeTest] 在接入真机后跑（样本目录存在时才执行）。
 */
class MotionPhotoParserTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeBytes(content: ByteArray, name: String = "sample"): File {
        val f = tmp.newFile(name)
        f.writeBytes(content)
        return f
    }

    /** 结构合法的 MP4 头（ftyp box）+ 填充数据，用于模拟嵌入视频段 */
    private fun mp4Payload(sizeBytes: Int): ByteArray {
        val ftyp = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,               // box size 24
            0x66, 0x74, 0x79, 0x70,               // "ftyp"
            0x69, 0x73, 0x6F, 0x6D,               // "isom"
            0x00, 0x00, 0x02, 0x00,               // minor version
            0x69, 0x73, 0x6F, 0x6D,               // compatible brands
            0x6D, 0x70, 0x34, 0x31
        )
        require(sizeBytes >= ftyp.size)
        return ftyp + ByteArray(sizeBytes - ftyp.size) { 0x0F }
    }

    /** 伪 JPEG（SOI/EOI 结构合法，不含 ftyp 字样），用于模拟 GainMap 段 */
    private fun fakeJpeg(sizeBytes: Int = 2048): ByteArray {
        val body = ByteArray((sizeBytes - 4).coerceAtLeast(0)) { (it % 200 + 1).toByte() }
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + body + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }

    private val xmpContainerElement: (Int) -> String = { videoLen ->
        """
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
        """.trimIndent()
    }

    private fun latin1(s: String): ByteArray = s.toByteArray(Charsets.ISO_8859_1)

    // ---- 级 1：XMP GCamera MotionPhoto Container ----

    @Test
    fun `级1_XMP_Container命中_末尾倒推offset`() {
        val video = mp4Payload(300 * 1024)
        val junk = ByteArray(200 * 1024) { 'K'.code.toByte() }
        val file = writeBytes(latin1(xmpContainerElement(video.size)) + junk + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.GCAMERA_CONTAINER, info!!.format)
        assertEquals(video.size.toLong(), info.length)
        assertEquals(file.length() - video.size, info.offset)
        assertTrue(MotionPhotoValidator.verify(file, info))
    }

    @Test
    fun `级1_属性形式XMP命中`() {
        val video = mp4Payload(64 * 1024)
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                xmlns:Container="http://ns.google.com/photos/1.0/container/"
                GCamera:MotionPhoto="1"
                GCamera:MotionPhotoPresentationTimestampUs="1234">
                <Container:Directory>
                  <rdf:Bag>
                    <rdf:li rdf:parseType="Resource">
                      <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg" Item:Length="123456"/>
                      <Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="${video.size}"/>
                    </rdf:li>
                  </rdf:Bag>
                </Container:Directory>
              </rdf:Description>
            </x:xmpmeta>
        """.trimIndent()
        val file = writeBytes(latin1(xmp) + fakeJpeg(100 * 1024) + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.GCAMERA_CONTAINER, info!!.format)
        assertEquals(file.length() - video.size, info.offset)   // 不被 Primary 的 Length 带偏
    }

    @Test
    fun `级1_小米MVIMG布局_GainMap项带Length与Padding_仍选视频项并扣除Padding`() {
        // 真机小米 15 Ultra 样本布局（2026-12-02 spike）：Primary(无Length) + GainMap(image/jpeg 带 Length) + MotionPhoto(video/mp4 Length+Padding)
        val video = mp4Payload(256 * 1024)
        val padding = 16
        val xmp = """
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
              GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" hdrgm:Version="1.0">
              <Container:Directory><rdf:Bag><rdf:li rdf:parseType="Resource">
                <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"/>
                <Container:Item Item:Mime="image/jpeg" Item:Length="769139" Item:Semantic="GainMap"/>
                <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${video.size}" Item:Padding="$padding"/>
              </rdf:li></rdf:Bag></Container:Directory>
            </rdf:Description>
        """.trimIndent()
        val primary = fakeJpeg(50 * 1024)
        val gainMap = fakeJpeg(769139 - 4)
        val file = writeBytes(latin1(xmp) + primary + gainMap + video + ByteArray(padding) { 0 })

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.GCAMERA_CONTAINER, info!!.format)
        assertEquals(file.length() - padding - video.size, info.offset)
        assertEquals(video.size.toLong(), info.length)
        assertTrue(MotionPhotoValidator.looksLikeMp4(file, info.offset))
    }

    @Test
    fun `级1_仅Primary带Length且无视频项_不命中`() {
        val xmp = """
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/">
              <GCamera:MotionPhoto>1</GCamera:MotionPhoto>
              <Container:Directory><rdf:Bag><rdf:li>
                <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg" Item:Length="1000"/>
              </rdf:li></rdf:Bag></Container:Directory>
            </rdf:Description>
        """.trimIndent()
        val file = writeBytes(latin1(xmp) + ByteArray(4096) { 1 })
        assertNull(MotionPhotoParser.parse(file))
    }

    @Test
    fun `级1_MotionPhoto为0不命中`() {
        val xmp = """<GCamera:MotionPhoto>0</GCamera:MotionPhoto>"""
        val junk = ByteArray(1024) { 'J'.code.toByte() }
        assertNull(MotionPhotoParser.parse(writeBytes(latin1(xmp) + junk)))
    }

    @Test
    fun `R1_尾部被GainMap占据_级1偏移失效_降级级4命中真正MP4起点`() {
        // 文件 = JPEG + MP4 + GainMap JPEG；XMP Item:Length 仍按 MP4 长度末尾倒推 → 偏移落到 GainMap 内
        val video = mp4Payload(256 * 1024)
        val gainMap = fakeJpeg(8 * 1024)
        val file = writeBytes(latin1(xmpContainerElement(video.size)) + fakeJpeg(50 * 1024) + video + gainMap)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.FTAIL, info!!.format)                 // 级 1 校验失败 → 兜底
        assertEquals(file.length() - gainMap.size - video.size, info.offset)
        assertEquals(video.size.toLong() + gainMap.size, info.length)  // 到文件尾（含 GainMap，提取时由播放器容忍）
        assertTrue(MotionPhotoValidator.looksLikeMp4(file, info.offset))
    }

    // ---- 级 2：XMP MicroVideo Offset ----

    @Test
    fun `级2_MicroVideoOffset元素形式命中`() {
        val video = mp4Payload(150 * 1024)
        val xmp = """
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/">
              <GCamera:MicroVideoVersion>1</GCamera:MicroVideoVersion>
              <GCamera:MicroVideoOffset>${video.size}</GCamera:MicroVideoOffset>
            </rdf:Description>
        """.trimIndent()
        val junk = ByteArray(100 * 1024) { 'K'.code.toByte() }
        val file = writeBytes(latin1(xmp) + junk + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.MICROVIDEO, info!!.format)
        assertEquals(file.length() - video.size, info.offset)
        assertEquals(video.size.toLong(), info.length)
    }

    @Test
    fun `级2_MicroVideoOffset属性形式与旧写法命中`() {
        val video = mp4Payload(80 * 1024)
        val xmp = """
            <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
              GCamera:MicroVideoVersion="1" GCamera:MicroVideo:Offset="${video.size}"/>
        """.trimIndent()
        val junk = ByteArray(32 * 1024) { 'K'.code.toByte() }
        val file = writeBytes(latin1(xmp) + junk + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.MICROVIDEO, info!!.format)
        assertEquals(file.length() - video.size, info.offset)
    }

    // ---- 级 3：三星 SEF 尾标 ----

    @Test
    fun `级3_SEF尾标命中`() {
        val video = mp4Payload(102400)
        val sefh = "SEFH".toByteArray(Charsets.ISO_8859_1)
        val lenLe = byteArrayOf(
            (video.size and 0xFF).toByte(),
            ((video.size shr 8) and 0xFF).toByte(),
            ((video.size shr 16) and 0xFF).toByte(),
            ((video.size shr 24) and 0xFF).toByte()
        )
        val seft = "SEFT".toByteArray(Charsets.ISO_8859_1)
        val file = writeBytes(fakeJpeg(4096) + video + sefh + lenLe + seft)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.SEF, info!!.format)
        assertEquals(4096L, info.offset)          // 视频从 JPEG 之后开始
        assertEquals(video.size.toLong(), info.length)
        assertTrue(MotionPhotoValidator.verify(file, info))
    }

    @Test
    fun `级3_视频数据内偶然出现SEFH_校验失败不误判`() {
        // SEFH 出现在视频内部且其后 4 字节不是合法长度 → 不以 SEF 命中；级 4 仍能找到 ftyp
        val video = mp4Payload(64 * 1024)
        val bad = "SEFH".toByteArray() + byteArrayOf(0x7F, 0x7F, 0x7F, 0x7F)
        val file = writeBytes(fakeJpeg(2048) + video + bad)
        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.FTAIL, info!!.format)
        assertEquals(2048L, info.offset)
    }

    // ---- 级 4：ftyp 兜底 ----

    @Test
    fun `级4_ftail兜底命中`() {
        val jpeg = fakeJpeg(1000)
        val video = mp4Payload(24)
        val file = writeBytes(jpeg + video)

        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.FTAIL, info!!.format)
        assertEquals(1000L, info.offset)
        assertEquals(file.length() - 1000, info.length)
    }

    @Test
    fun `级4_视频超过1MB_旧尾段限制不再漏检`() {
        val video = mp4Payload(3 * 1024 * 1024 + 123)
        val file = writeBytes(fakeJpeg(5000) + video, name = "big")
        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(LiveFormats.FTAIL, info!!.format)
        assertEquals(5000L, info.offset)
    }

    @Test
    fun `级4_视频内伪ftyp字符串_由box校验排除`() {
        // 视频段内部出现 "ftyp" 字样但前 4 字节 size 不合法 → 跳过，命中真正的起点
        val video = mp4Payload(64 * 1024)
        val fake = "xxftyp".toByteArray()
        System.arraycopy(fake, 0, video, 4096, fake.size)
        val file = writeBytes(fakeJpeg(1000) + video)
        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(1000L, info!!.offset)
    }

    @Test
    fun `级4_跨扫描窗口边界_重叠捕获`() {
        val video = mp4Payload(4 * 1024 * 1024 + 32)   // ftyp 起点距文件尾 > 一个窗口
        val file = writeBytes(fakeJpeg(2048) + video, name = "window")
        val info = MotionPhotoParser.parse(file)
        assertNotNull(info)
        assertEquals(2048L, info!!.offset)
    }

    // ---- 负样本 ----

    @Test
    fun `普通JPEG不识别`() {
        assertNull(MotionPhotoParser.parse(writeBytes(ByteArray(64 * 1024) { 'J'.code.toByte() })))
    }

    @Test
    fun `带XMP但视频段不是MP4_不识别`() {
        val video = ByteArray(64 * 1024) { 0x0F }    // 无 ftyp
        val file = writeBytes(latin1(xmpContainerElement(video.size)) + ByteArray(4096) + video)
        assertNull(MotionPhotoParser.parse(file))
    }

    @Test
    fun `空文件不识别_不崩溃`() {
        assertNull(MotionPhotoParser.parse(writeBytes(ByteArray(0), name = "empty")))
    }

    @Test
    fun `文件不存在不崩溃`() {
        assertNull(MotionPhotoParser.parse(File(tmp.root, "nope.jpg")))
    }

    // ---- 校验器 ----

    @Test
    fun `looksLikeMp4_拒绝随机数据`() {
        val file = writeBytes(ByteArray(4096) { 7 })
        assertFalse(MotionPhotoValidator.looksLikeMp4(file, 0))
        assertFalse(MotionPhotoValidator.looksLikeMp4(file, 4090))
        assertFalse(MotionPhotoValidator.looksLikeMp4(file, -1))
    }

    @Test
    fun `verify_长度不达文件尾_判失败`() {
        val video = mp4Payload(4096)
        val file = writeBytes(fakeJpeg(100) + video)
        val ok = MotionPhotoParser.LiveInfo(100, 4096, LiveFormats.FTAIL)
        val bad = MotionPhotoParser.LiveInfo(100, 4000, LiveFormats.FTAIL)
        assertTrue(MotionPhotoValidator.verify(file, ok))
        assertFalse(MotionPhotoValidator.verify(file, bad))
    }
}
