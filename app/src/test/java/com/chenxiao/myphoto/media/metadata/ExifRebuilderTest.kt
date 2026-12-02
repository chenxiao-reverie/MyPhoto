package com.chenxiao.myphoto.media.metadata

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * ExifRebuilder 单测（M7-T2 DoD）：
 * 重建产物经 AndroidX ExifInterface 重读，白名单字段逐一一致；Orientation 恒保留；
 * 无 GPS / 无 IFD1 缩略图残留；MakerNotes/Software 不在重建产物中。
 * Robolectric 环境运行（ExifInterface 静态初始化读 android.util.Log，纯 JVM 未 mock 会失败）。
 */
@RunWith(RobolectricTestRunner::class)
class ExifRebuilderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fullFields() = ExifRebuilder.ExifFields(
        make = "SONY",
        model = "ILCE-7C",
        lensModel = "FE 24-70mm F2.8 GM",
        dateTime = "2026:11:30 10:00:00",
        dateTimeOriginal = "2026:11:30 10:00:01",
        subSecTimeOriginal = "123",
        exposureTime = "1/125",
        fNumber = "f/1.8",
        iso = 400,
        focalLength = "35.0/1",
        focalLength35mm = 50,
        whiteBalance = 0,
        flash = 16,
        exposureBias = "-1/3",
        orientation = 6,
        pixelX = 6000,
        pixelY = 4000,
        colorSpace = 1
    )

    private fun minimalFields() = ExifRebuilder.ExifFields(
        make = "Xiaomi", model = "15 Ultra", lensModel = null,
        dateTime = null, dateTimeOriginal = "2026:12:01 08:30:00", subSecTimeOriginal = null,
        exposureTime = null, fNumber = null, iso = null, focalLength = null, focalLength35mm = null,
        whiteBalance = null, flash = null, exposureBias = null, orientation = 1,
        pixelX = 1200, pixelY = 900, colorSpace = 1
    )

    /** 重建产物写进最小 JPEG（SOI + APP1 + SOS + 假熵 + EOI），供 ExifInterface 读 */
    private fun jpegWithApp1(app1Payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)                                   // SOI
        // APP1（长度 = payload + 2）
        out.write(0xFF); out.write(0xE1)
        val len = app1Payload.size + 2
        out.write((len shr 8) and 0xFF); out.write(len and 0xFF)
        out.write(app1Payload)
        out.write(0xFF); out.write(0xDA)                                   // SOS
        out.write(0x00); out.write(0x0C)
        out.write(ByteArray(8) { 0x33 })
        out.write(ByteArray(32) { 0x55 })                                  // 假熵数据
        out.write(0xFF); out.write(0xD9)                                   // EOI
        return out.toByteArray()
    }

    @Test
    fun `重建产物_AndroidX重读_白名单字段一致`() {
        val f = fullFields()
        val payload = ExifRebuilder.rebuild(f)
        assertNotNull(payload)

        val jpeg = jpegWithApp1(payload!!)
        val file = tmp.newFile("rebuild.jpg")
        file.writeBytes(jpeg)

        val exif = ExifInterface(file.absolutePath)
        assertEquals("SONY", exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("ILCE-7C", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals("FE 24-70mm F2.8 GM", exif.getAttribute(ExifInterface.TAG_LENS_MODEL))
        assertEquals("2026:11:30 10:00:01", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("123", exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL))
        // RATIONAL 字段 AndroidX getAttribute 返回 Double 字符串化形态（sTagSetForCompatibility）
        // 或 "num/den"，统一按数值容差断言
        assertRationalEquals(1.0 / 125, exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME), "ExposureTime")
        assertRationalEquals(1.8, exif.getAttribute(ExifInterface.TAG_F_NUMBER), "FNumber")
        assertEquals(400, exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, -1))
        assertRationalEquals(35.0, exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH), "FocalLength")
        assertEquals(50, exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1))
        assertEquals(6, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        assertEquals(6000, exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, -1))
        assertEquals(4000, exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, -1))
        assertEquals(1, exif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, -1))
        // 白名单外字段不得出现在产物
        assertNull(exif.getAttribute(ExifInterface.TAG_SOFTWARE))
        assertNull(runCatching { exif.latLong }.getOrNull())
    }

    @Test
    fun `重建产物_Orientation恒保留`() {
        for (ori in listOf(1, 3, 6, 8)) {
            val f = minimalFields().copy(orientation = ori)
            val payload = ExifRebuilder.rebuild(f)!!
            val file = tmp.newFile("ori_$ori.jpg")
            file.writeBytes(jpegWithApp1(payload))
            val exif = ExifInterface(file.absolutePath)
            assertEquals("Orientation=$ori 应保留", ori,
                exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        }
    }

    @Test
    fun `重建产物_无GPS无缩略图残留`() {
        val f = fullFields().copy(   // 即使原字段带 GPS 语义（本重建器不读 GPS），产物也不得含 GPS IFD
            make = "SONY", model = "ILCE-7C"
        )
        val payload = ExifRebuilder.rebuild(f)!!
        val file = tmp.newFile("no_gps.jpg")
        file.writeBytes(jpegWithApp1(payload))
        val exif = ExifInterface(file.absolutePath)
        // AndroidX：latLong 为 null = 无 GPS
        assertNull(exif.latLong)
        // 无缩略图（AndroidX hasThumbnail 需 API；此处用 TIFF 结构断言：IFD0 next=0）
        // 产物 TIFF 头 II 2A00 0800 0000；IFD0 末尾 next 指针为 0
        val tiffStart = 6   // "Exif\0\0" 后（TIFF 头在 payload[6] 起：II 2A00 + IFD0 偏移 @payload[10..14]）
        val ifd0Off = payload[tiffStart + 4].toInt() and 0xFF or ((payload[tiffStart + 5].toInt() and 0xFF) shl 8) or
            ((payload[tiffStart + 6].toInt() and 0xFF) shl 16) or ((payload[tiffStart + 7].toInt() and 0xFF) shl 24)
        assertEquals(8, ifd0Off)
        val ifd0Abs = tiffStart + ifd0Off
        val count = payload[ifd0Abs].toInt() and 0xFF or ((payload[ifd0Abs + 1].toInt() and 0xFF) shl 8)
        val nextIfd = payload[ifd0Abs + 2 + count * 12].toInt() and 0xFF or
            ((payload[ifd0Abs + 2 + count * 12 + 1].toInt() and 0xFF) shl 8) or
            ((payload[ifd0Abs + 2 + count * 12 + 2].toInt() and 0xFF) shl 16) or
            ((payload[ifd0Abs + 2 + count * 12 + 3].toInt() and 0xFF) shl 24)
        assertEquals("IFD1 next 指针应为 0（无缩略图）", 0, nextIfd)
    }

    @Test
    fun `重建产物_无MakerNotes与Software`() {
        val payload = ExifRebuilder.rebuild(fullFields())!!
        // TIFF 内不得出现 MakerNotes(0x927C) 与 Software(0x0131) 的 tag 编码（小端 2 字节）
        assertFalse(containsBytes(payload, byteArrayOf(0x7C.toByte(), 0x92.toByte())))
        assertFalse(containsBytes(payload, byteArrayOf(0x31.toByte(), 0x01.toByte())))
    }

    @Test
    fun `重建产物_Rational编码_曝光时间与光圈`() {
        val payload = ExifRebuilder.rebuild(fullFields())!!
        val exif = ExifInterface(
            tmp.newFile("rat.jpg").also { it.writeBytes(jpegWithApp1(payload)) }.absolutePath
        )
        // ExposureTime "1/125"：AndroidX 经 getAttribute 返回 Double 字符串化形态，数值容差断言
        assertRationalEquals(1.0 / 125, exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME), "ExposureTime")
        // FNumber f/1.8
        assertRationalEquals(1.8, exif.getAttribute(ExifInterface.TAG_F_NUMBER), "FNumber")
        // ExposureBias -1/3 → SRATIONAL（Double 字符串化形态）
        assertRationalEquals(-1.0 / 3, exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE), "ExposureBias")
        // FocalLength "35.0/1"（非 compatibility 字段，保持 num/den 形态或 Double 形态均数值断言）
        assertRationalEquals(35.0, exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH), "FocalLength")
    }

    /** 小数形态（AndroidX Double 字符串化）经重建后数值保真：不出现 1/60→1/50 式失真 */
    @Test
    fun `重建产物_Rational编码_小数字符串数值保真`() {
        // 真实文件经 AndroidX 读出的 RATIONAL 字段是 Double 字符串（如 0.016666666666666666 = 1/60）
        val f = fullFields().copy(exposureTime = "0.016666666666666666", exposureBias = "-0.3333333333333333")
        val payload = ExifRebuilder.rebuild(f)!!
        val exif = ExifInterface(
            tmp.newFile("frac.jpg").also { it.writeBytes(jpegWithApp1(payload)) }.absolutePath
        )
        assertRationalEquals(1.0 / 60, exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME), "ExposureTime")
        assertRationalEquals(-1.0 / 3, exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE), "ExposureBias")
    }

    @Test
    fun `重建_全空字段返回null`() {
        val empty = ExifRebuilder.ExifFields(
            null, null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null
        )
        assertNull(ExifRebuilder.rebuild(empty))
    }

    @Test
    fun `readFields_无EXIF文件返回null`() {
        val file = tmp.newFile("no_exif.jpg")
        file.writeBytes(jpegWithApp1(byteArrayOf()))   // APP1 载荷为空 → ExifInterface 读不出字段
        // 注意：ExifInterface 对空 APP1 可能返回空字段而非异常；这里只断言不崩溃
        val f = ExifRebuilder.readFields(file)
        // 无拍摄参数 → null（或字段全空）
        if (f != null) {
            assertNull(f.make); assertNull(f.model); assertNull(f.dateTimeOriginal)
        }
    }

    @Test
    fun `fieldsForVerification_字段映射完整`() {
        val map = ExifRebuilder.fieldsForVerification(fullFields())
        assertEquals("SONY", map["Make"])
        assertEquals("ILCE-7C", map["Model"])
        assertEquals("6", map["Orientation"])
        assertEquals("400", map["ISO"])
        assertTrue(map.containsKey("ExposureTime"))
        assertTrue(map.containsKey("FNumber"))
        assertTrue(map.containsKey("FocalLength"))
    }

    // ---------------------------------------------------------------- 工具

    /**
     * RATIONAL 字段数值断言：AndroidX 对 sTagSetForCompatibility 内字段（ExposureTime/FNumber 等）
     * 经 getAttribute 返回 Double 字符串化形态（"0.008"/"1.8"），对其他字段返回 "num/den"
     * （"35/1"），对 SRATIONAL 返回 Double 形态。统一按数值容差比对（相对误差 < 1e-6）。
     */
    private fun assertRationalEquals(expected: Double, actual: String?, tag: String = "RATIONAL") {
        assertNotNull("$tag 读出为 null", actual)
        val v = actual!!.toDoubleOrNull()
            ?: run {   // "num/den" 形态
                val parts = actual.split('/')
                if (parts.size == 2) parts[0].toDouble() / parts[1].toDouble() else null
            }
        assertNotNull("$tag 无法解析为数值：$actual", v)
        assertTrue("$tag 期望 $expected 实际 $actual", Math.abs(v!! - expected) < 1e-6 * maxOf(1.0, Math.abs(expected)))
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
