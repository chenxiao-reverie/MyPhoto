package com.chenxiao.myphoto.media.metadata

import android.content.Context
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SanitizeOutputMode
import com.chenxiao.myphoto.data.settings.SanitizeSaveLocation
import com.chenxiao.myphoto.media.live.MotionPhotoParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * SanitizePipeline 端到端单测（M7-T3 DoD，方案书 §16.9）：
 * 合成污染样本（JPEG 含 EXIF 白名单字段 + GPS IFD + IFD1 缩略图 + MakerNotes + Software +
 * 独立 XMP/IPTC/C2PA/COM/Adobe 段 + ICC；PNG 含 tEXt/eXIf；WebP 含 EXIF/XMP chunk）→ 净化 →
 * - 像素段逐字节一致（JPEG SOS 后 / PNG IDAT / WebP VP8 系）
 * - 非白名单段消失（XMP/IPTC/C2PA/COM/Adobe/APP 段；EXIF 内 MakerNotes/Software/GPS/缩略图）
 * - 白名单 EXIF 字段经 AndroidX 重读一致、Orientation 保留
 * - 三态落盘（SAVE_AS 默认；OVERWRITE 原图进回收站可逆）
 * - live 图净化后 GCamera XMP 与尾部 MP4 保留、仍可识别动态段
 * - RAW/HEIC 拒绝不落盘
 *
 * 注意（方案书 §9.3 M7 偏差）：keepGps/keepThumbnail 开关当前语义=接口预留——ExifRebuilder
 * 不提取原 GPS/IFD1 字节，重建产物恒不含 GPS/缩略图（「开关打开仍去除」）。本测试按当前实现断言。
 * Robolectric 环境运行（ExifInterface / Room / Environment 均为纯 Java 实现）。
 */
@RunWith(RobolectricTestRunner::class)
class SanitizePipelineLogicTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: MyPhotoDatabase
    private lateinit var trashRepository: TrashRepository
    private lateinit var settings: TestAppSettings
    private lateinit var pipeline: SanitizePipeline
    private lateinit var workDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        trashRepository = TrashRepository(context, db.mediaDao())
        settings = TestAppSettings()
        val outputPolicy = SanitizeOutputPolicy(settings, trashRepository)
        pipeline = SanitizePipeline(outputPolicy)
        workDir = tmp.newFolder("sanitize")
    }

    @After
    fun teardown() {
        db.close()
    }

    // ---------------------------------------------------------------- 样本构造

    /**
     * 合成污染 JPEG：
     * SOI + APP0(JFIF) + APP1(Exif，含 Make/Model/DateTime/Orientation/PixelX·Y/ColorSpace +
     * ExifIFD 内 ExposureTime/FNumber/ISO/FocalLength/Focal35/MakerNotes + GPS IFD + Software/Artist +
     * IFD1 缩略图) + APP1(独立 XMP) + APP2(ICC) + APP11(C2PA/JUMBF) + APP13(IPTC) + APP14(Adobe) +
     * COM + SOF0 + DQT + DHT + SOS + 假熵像素 + EOI
     */
    private fun buildPollutedJpeg(withExif: Boolean = true, withIcc: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)                                   // SOI
        writeSeg(out, 0xE0, jfifPayload())                                 // APP0 JFIF（保留段）
        if (withExif) {
            val tiff = pollutedTiff()
            val payload = exifHeader() + tiff
            writeSeg(out, 0xE1, payload)
        }
        writeSeg(out, 0xE1, "http://ns.adobe.com/xap/1.0/<x:xmpmeta>".toByteArray(Charsets.ISO_8859_1))
        if (withIcc) writeSeg(out, 0xE2, ByteArray(64) { 0xAB.toByte() })  // ICC 色彩配置（保留段）
        writeSeg(out, 0xEB, "jumbf c2pa".toByteArray())                    // APP11 JUMBF/C2PA
        writeSeg(out, 0xED, "Photoshop IPTC".toByteArray())                // APP13 IPTC
        writeSeg(out, 0xEE, "Adobe".toByteArray())                         // APP14 Adobe
        writeSeg(out, 0xFE, "editor comment".toByteArray())                // COM
        val sof = byteArrayOf(8, 0, 1, 1, 0x11, 0, 3, 'R'.code.toByte(), 0x11, 0, 2, 2, 0x11, 1)
        writeSeg(out, 0xC0, sof)                                           // SOF0
        writeSeg(out, 0xDB, ByteArray(67) { 0 })                           // DQT
        writeSeg(out, 0xC4, ByteArray(30) { 0 })                           // DHT
        out.write(0xFF); out.write(0xDA)                                   // SOS
        out.write(0x00); out.write(0x0C)
        out.write(ByteArray(10))
        val pixels = ByteArray(64) { (0x30 + it).toByte() }
        out.writeAll(pixels)
        out.write(0xFF); out.write(0xD9)                                   // EOI
        return out.toByteArray()
    }

    private fun jfifPayload() = byteArrayOf(
        'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0,
        1, 1, 0, 0, 0, 1, 0, 1, 0, 0
    )

    private fun exifHeader() = byteArrayOf(
        'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0
    )

    /**
     * 污染 TIFF（小端）布局（tag 均按规范归属 IFD：ColorSpace/PixelX·Y/LensModel 属 ExifIFD，
     * 放 IFD0 会被 AndroidX 忽略）：
     * IFD0 @8（8 条：Make/Model/Orientation/Software/DateTime/Artist/ExifIFD 指针/GPS 指针）
     *   → ExifIFD @110（14 条：ExposureTime/FNumber/ISO/DateTimeOriginal/ExposureBias/Flash/
     *     FocalLength/MakerNotes/SubSecTimeOriginal/ColorSpace/PixelX·Y/Focal35/LensModel）
     *   → GPS IFD @284（1 条 LatitudeRef）→ IFD1 @302（缩略图 Compression）→ 外存区 @320
     *     （字符串 + 4 条 RATIONAL/SRATIONAL）
     */
    private fun pollutedTiff(): ByteArray {
        val out = ByteArrayOutputStream()
        // 头：II + 42 + IFD0 偏移 8
        out.write('I'.code); out.write('I'.code); out.write(0x2A); out.write(0)
        out.write(8); out.write(0); out.write(0); out.write(0)

        // ---- IFD0 @8：8 条升序（8 + 2 + 8*12 + 4 = 110）----
        out.write(8); out.write(0)
        ifdEntry(out, 0x010F, 2, 5, MAKE_OFF)        // Make → 外存
        ifdEntry(out, 0x0110, 2, 9, MODEL_OFF)       // Model → 外存
        ifdEntry(out, 0x0112, 3, 1, 6)               // Orientation = 6
        ifdEntry(out, 0x0131, 2, 9, SW_OFF)          // Software → 外存（应去除）
        ifdEntry(out, 0x0132, 2, 20, DT_OFF)         // DateTime → 外存
        ifdEntry(out, 0x013B, 2, 4, ARTIST_OFF)      // Artist → 外存（应去除）
        ifdEntry(out, 0x8769, 4, 1, EXIF_IFD_OFF)    // ExifIFD 指针
        ifdEntry(out, 0x8825, 4, 1, GPS_IFD_OFF)     // GPS IFD 指针
        out.write(IFD1_OFF); out.write(0); out.write(0); out.write(0)   // IFD0 next = IFD1

        // ---- ExifIFD @110：14 条升序（110 + 2 + 14*12 + 4 = 284）----
        check(out.size() == EXIF_IFD_OFF) { "ExifIFD 布局错位：${out.size()}" }
        out.write(14); out.write(0)
        ifdEntry(out, 0x829A, 5, 1, RAT_OFF)         // ExposureTime → 外存
        ifdEntry(out, 0x829D, 5, 1, RAT_OFF + 8)     // FNumber → 外存
        ifdEntry(out, 0x8827, 3, 1, 400)             // ISOSpeedRatings
        ifdEntry(out, 0x9003, 2, 20, DTO_OFF)        // DateTimeOriginal → 外存
        ifdEntry(out, 0x9204, 10, 1, RAT_OFF + 24)   // ExposureBiasValue(SRATIONAL) → 外存
        ifdEntry(out, 0x9209, 3, 1, 16)              // Flash
        ifdEntry(out, 0x920A, 5, 1, RAT_OFF + 16)    // FocalLength → 外存
        ifdEntry(out, 0x927C, 7, 4, 0x04030201)      // MakerNotes 内联（应去除）
        // SubSecTimeOriginal "123\0"：count=4×typeSize=1=4 ≤ 4 → 必须内联（TIFF 规范），
        // 直接把 4 字节 ASCII 写入条目 value 字段（小端字节序拼 int）
        ifdEntry(out, 0x9291, 2, 4, '1'.code or ('2'.code shl 8) or ('3'.code shl 16))
        ifdEntry(out, 0xA001, 3, 1, 1)               // ColorSpace = sRGB
        ifdEntry(out, 0xA002, 4, 1, 6000)            // PixelXDimension
        ifdEntry(out, 0xA003, 4, 1, 4000)            // PixelYDimension
        ifdEntry(out, 0xA405, 3, 1, 50)              // FocalLengthIn35mmFilm
        ifdEntry(out, 0xA434, 2, 19, LENS_OFF)       // LensModel → 外存（应保留）
        out.write(0); out.write(0); out.write(0); out.write(0)

        // ---- GPS IFD @284：1 条（284 + 2 + 12 + 4 = 302）----
        check(out.size() == GPS_IFD_OFF) { "GPS IFD 布局错位：${out.size()}" }
        out.write(1); out.write(0)
        ifdEntry(out, 0x0001, 2, 2, 'N'.code shl 8)  // GPSLatitudeRef 内联 'N'
        out.write(0); out.write(0); out.write(0); out.write(0)

        // ---- IFD1（缩略图）@302：1 条（302 + 2 + 12 + 4 = 320）----
        check(out.size() == IFD1_OFF) { "IFD1 布局错位：${out.size()}" }
        out.write(1); out.write(0)
        ifdEntry(out, 0x0103, 3, 1, 6)               // Compression = 6
        out.write(0); out.write(0); out.write(0); out.write(0)

        // ---- 外存区 @320 起（padTo 负责对齐各字段偏移）----
        padTo(out, MAKE_OFF)
        out.writeAll("SONY\u0000".toByteArray(Charsets.US_ASCII))              // @320
        padTo(out, MODEL_OFF)
        out.writeAll("ILCE-7C\u0000".toByteArray(Charsets.US_ASCII))           // @326
        padTo(out, DT_OFF)
        out.writeAll("2026:11:30 10:00:00\u0000".toByteArray(Charsets.US_ASCII))  // @335
        padTo(out, SW_OFF)
        out.writeAll("TestSoft\u0000".toByteArray(Charsets.US_ASCII))          // @356
        padTo(out, ARTIST_OFF)
        out.writeAll("me\u0000".toByteArray(Charsets.US_ASCII))                // @366
        padTo(out, LENS_OFF)
        out.writeAll("FE 24-70mm F2.8 GM\u0000".toByteArray(Charsets.US_ASCII)) // @370
        padTo(out, RAT_OFF)
        // ExposureTime 1/125
        out.write(1); out.write(0); out.write(0); out.write(0)
        out.write(125); out.write(0); out.write(0); out.write(0)
        // FNumber 18/10 (f/1.8)
        out.write(18); out.write(0); out.write(0); out.write(0)
        out.write(10); out.write(0); out.write(0); out.write(0)
        // FocalLength 35/1
        out.write(35); out.write(0); out.write(0); out.write(0)
        out.write(1); out.write(0); out.write(0); out.write(0)
        // ExposureBiasValue -1/3（SRATIONAL：分子 4LE + 分母 4LE；-1 的 32 位补码 = FFFFFFFF）
        out.write(0xFF); out.write(0xFF); out.write(0xFF); out.write(0xFF)
        out.write(3); out.write(0); out.write(0); out.write(0)
        // DateTimeOriginal @DTO_OFF
        padTo(out, DTO_OFF)
        out.writeAll("2026:11:30 10:00:01\u0000".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun ifdEntry(out: ByteArrayOutputStream, tag: Int, type: Int, count: Int, value: Int) {
        out.write(tag and 0xFF); out.write(tag shr 8)
        out.write(type); out.write(0)
        out.write(count); out.write(0); out.write(0); out.write(0)
        out.write(value and 0xFF); out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF); out.write((value shr 24) and 0xFF)
    }

    private fun padTo(out: ByteArrayOutputStream, target: Int) {
        while (out.size() < target) out.write(0)
    }

    private fun writeSeg(out: ByteArrayOutputStream, marker: Int, payload: ByteArray) {
        val len = payload.size + 2
        out.write(0xFF); out.write(marker)
        out.write((len shr 8) and 0xFF); out.write(len and 0xFF)
        out.writeAll(payload)
    }

    /** TIFF 布局偏移（相对 TIFF 头） */
    private companion object Layout {
        const val EXIF_IFD_OFF = 110
        const val GPS_IFD_OFF = 284
        const val IFD1_OFF = 302
        const val MAKE_OFF = 320
        const val MODEL_OFF = 326
        const val DT_OFF = 335
        const val SW_OFF = 356
        const val ARTIST_OFF = 366
        const val LENS_OFF = 370
        const val RAT_OFF = 390      // ET@390 FN@398 FL@406 Bias@414
        const val DTO_OFF = 422
    }

    /** 合成污染 PNG：签名 + IHDR + tEXt + eXIf + IDAT + IEND */
    private fun buildPollutedPng(): ByteArray {
        val out = ByteArrayOutputStream()
        // PNG 签名首字节 0x89（不是 0x8A——metadata-extractor PngChunkReader 严格校验）
        out.writeAll(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        out.writeAll(pngChunk("IHDR", ByteArray(13)))
        out.writeAll(pngChunk("tEXt", "Comment\u0000polluted".toByteArray()))
        out.writeAll(pngChunk("eXIf", exifHeader()))
        out.writeAll(pngChunk("IDAT", ByteArray(32) { 0x55 }))
        out.writeAll(pngChunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((data.size shr 24) and 0xFF); out.write((data.size shr 16) and 0xFF)
        out.write((data.size shr 8) and 0xFF); out.write(data.size and 0xFF)
        out.writeAll(type.toByteArray(Charsets.US_ASCII))
        out.writeAll(data)
        out.write(0); out.write(0); out.write(0); out.write(0)   // CRC 占位（解析不校验）
        return out.toByteArray()
    }

    /** 合成污染 WebP：RIFF/WEBP + VP8 + EXIF chunk + XMP chunk */
    private fun buildPollutedWebp(): ByteArray {
        val body = ByteArrayOutputStream()
        body.writeAll(webpChunk("VP8 ", ByteArray(16) { 0x66 }))
        body.writeAll(webpChunk("EXIF", exifHeader()))
        body.writeAll(webpChunk("XMP ", "<x:xmpmeta>".toByteArray()))
        val payload = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.writeAll("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(payload.size and 0xFF); out.write((payload.size shr 8) and 0xFF)
        out.write((payload.size shr 16) and 0xFF); out.write((payload.size shr 24) and 0xFF)
        out.writeAll("WEBP".toByteArray(Charsets.US_ASCII))
        out.writeAll(payload)
        return out.toByteArray()
    }

    private fun webpChunk(type: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.writeAll(type.toByteArray(Charsets.US_ASCII))
        out.write(data.size and 0xFF); out.write((data.size shr 8) and 0xFF)
        out.write((data.size shr 16) and 0xFF); out.write((data.size shr 24) and 0xFF)
        out.writeAll(data)
        if (data.size and 1 == 1) out.write(0)   // 奇数补 padding
        return out.toByteArray()
    }

    /**
     * live 样本（真实 MVIMG 形态）：
     * 污染 JPEG 头段（含 GCamera XMP APP1）+ SOS + 假熵像素 + EOI + 尾部 MP4（ftyp box）。
     * GCamera XMP 在像素之前（APP1 区），MP4 在 EOI 之后。
     */
    private fun buildLiveJpeg(): Pair<ByteArray, ByteArray> {
        val mp4 = byteArrayOf(
            0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0, 0, 0, 0, 'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
        )
        val xmp = ("http://ns.adobe.com/xap/1.0/ " +
            "<x:xmpmeta xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\">" +
            "<GCamera:MotionPhoto=\"1\"/>" +
            "<Container:Directory>" +
            "<Container:Item Item:Mime=\"video/mp4\" Item:Length=\"${mp4.size}\"/>" +
            "</Container:Directory></x:xmpmeta>").toByteArray(Charsets.ISO_8859_1)

        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)                                   // SOI
        writeSeg(out, 0xE0, jfifPayload())
        writeSeg(out, 0xE1, exifHeader() + miniTiffMake())                 // EXIF（Make=SANYO 供白名单断言）
        writeSeg(out, 0xE1, xmp)                                           // GCamera XMP APP1（live 保留）
        writeSeg(out, 0xFE, "editor comment".toByteArray())                // COM（去除）
        val sof = byteArrayOf(8, 0, 1, 1, 0x11, 0, 3, 'R'.code.toByte(), 0x11, 0, 2, 2, 0x11, 1)
        writeSeg(out, 0xC0, sof)
        writeSeg(out, 0xDB, ByteArray(67) { 0 })
        writeSeg(out, 0xC4, ByteArray(30) { 0 })
        out.write(0xFF); out.write(0xDA)                                   // SOS
        out.write(0x00); out.write(0x0C)
        out.write(ByteArray(10))
        out.writeAll(ByteArray(64) { (0x30 + it).toByte() })               // 假熵像素
        out.write(0xFF); out.write(0xD9)                                   // EOI
        out.writeAll(mp4)                                                  // 尾部 MP4（live 视频段）
        return Pair(out.toByteArray(), mp4)
    }

    /** 最小 TIFF：IFD0(Make=SANYO) + ExifIFD(ExposureTime) */
    private fun miniTiffMake(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write('I'.code); out.write('I'.code); out.write(0x2A); out.write(0)
        out.write(8); out.write(0); out.write(0); out.write(0)
        // IFD0 @8：3 条（Make / ExifIFD 指针 / Orientation）
        out.write(3); out.write(0)
        ifdEntry(out, 0x010F, 2, 5, 100)       // Make → 外存 @100 "SANYO"
        ifdEntry(out, 0x8769, 4, 1, 50)        // ExifIFD @50
        ifdEntry(out, 0x0112, 3, 1, 1)         // Orientation = 1
        out.write(0); out.write(0); out.write(0); out.write(0)   // next=0
        // ExifIFD @50：1 条 ExposureTime（50 + 2 + 12 + 4 = 68）
        check(out.size() == 50) { "miniTiff ExifIFD 错位" }
        out.write(1); out.write(0)
        ifdEntry(out, 0x829A, 5, 1, 68)        // ExposureTime → 外存 @68
        out.write(0); out.write(0); out.write(0); out.write(0)
        // 外存区 @68：ExposureTime 1/60 (8B)；Make @100
        padTo(out, 68)
        out.write(1); out.write(0); out.write(0); out.write(0)
        out.write(60); out.write(0); out.write(0); out.write(0)
        padTo(out, 100)
        out.writeAll("SANYO\u0000".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- 用例

    @Test
    fun `分派_JPEG与PNG与WebP可净化_RAW与HEIC与视频与GIF不支持`() {
        assertEquals(SanitizePipeline.Dispatch.JPEG, SanitizePipeline.dispatchOf("jpg", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.JPEG, SanitizePipeline.dispatchOf("jpeg", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.JPEG, SanitizePipeline.dispatchOf("JPG", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.PNG, SanitizePipeline.dispatchOf("png", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.WEBP, SanitizePipeline.dispatchOf("webp", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.UNSUPPORTED, SanitizePipeline.dispatchOf("arw", Categories.RAW))
        assertEquals(SanitizePipeline.Dispatch.UNSUPPORTED, SanitizePipeline.dispatchOf("dng", Categories.RAW))
        assertEquals(SanitizePipeline.Dispatch.UNSUPPORTED, SanitizePipeline.dispatchOf("heic", Categories.PHOTO))
        assertEquals(SanitizePipeline.Dispatch.UNSUPPORTED, SanitizePipeline.dispatchOf("mp4", Categories.VIDEO))
        assertEquals(SanitizePipeline.Dispatch.UNSUPPORTED, SanitizePipeline.dispatchOf("gif", Categories.PHOTO))
        assertEquals(
            SanitizePipeline.Dispatch.JPEG,
            SanitizePipeline.dispatchOf("jpg", Categories.LIVE_PHOTO)
        )
    }

    @Test
    fun `净化_JPEG_去非白名单段与EXIF非白名单字段_像素零改动`() = runBlocking {
        val src = File(workDir, "dirty.jpg")
        val before = buildPollutedJpeg()
        src.writeBytes(before)
        val item = insertItem(src, Categories.PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)

        assertTrue(r.success)
        // SAVE_AS + SUFFIX：输出到原目录 name_sanitized.ext 副本（v1.5 起 _compressed→_sanitized）
        assertEquals("dirty_sanitized.jpg", File(r.outputPath!!).name)
        val after = File(r.outputPath!!).readBytes()
        // 像素零改动：SOS 后熵编码段逐字节一致
        // 注意：assertEquals 对 ByteArray 比较的是引用（[B@hash），必须用 assertArrayEquals
        val beforePixels = jpegPixels(before); val afterPixels = jpegPixels(after)
        assertNotNull("原图像素段定位失败", beforePixels)
        assertNotNull("产物像素段定位失败", afterPixels)
        assertArrayEquals(beforePixels, afterPixels)
        assertFalse("原图未被覆盖", src.readBytes().contentEquals(after))
        // 白名单字段重读一致
        // 注意：ExposureTime/FNumber 属 sTagSetForCompatibility，AndroidX getAttribute 返回 Double
        // 字符串化形态（"0.008"/"1.8"）而非 "num/den"，断言用数值容差；其余字段保持字符串精确比对。
        val exif = ExifInterface(r.outputPath!!)
        assertEquals("SONY", exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("ILCE-7C", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals("2026:11:30 10:00:00", exif.getAttribute(ExifInterface.TAG_DATETIME))
        assertEquals(6, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        assertRationalEquals(1.0 / 125, exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
        assertRationalEquals(1.8, exif.getAttribute(ExifInterface.TAG_F_NUMBER))
        assertEquals(400, exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, -1))
        assertEquals(50, exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1))
        assertEquals("2026:11:30 10:00:01", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("123", exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL))
        assertEquals(16, exif.getAttributeInt(ExifInterface.TAG_FLASH, -1))
        assertRationalEquals(35.0, exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH))
        assertRationalEquals(-1.0 / 3, exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE))
        assertEquals("FE 24-70mm F2.8 GM", exif.getAttribute(ExifInterface.TAG_LENS_MODEL))
        assertEquals(1, exif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, -1))
        assertEquals(6000, exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, -1))
        assertEquals(4000, exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, -1))
        // 去除项断言
        assertNull("GPS 应去除", runCatching { exif.latLong }.getOrNull())
        assertFalse("MakerNotes 应去除", containsBytes(after, byteArrayOf(0x7C.toByte(), 0x92.toByte())))
        assertFalse("Software 应去除", (exif.getAttribute(ExifInterface.TAG_SOFTWARE) ?: "").isNotEmpty())
        // 非白名单段消失（XMP/IPTC/C2PA/COM/Adobe 文本特征）
        val headText = String(after.copyOfRange(0, minOf(after.size, 512 * 1024)), Charsets.ISO_8859_1)
        assertFalse("独立 XMP APP1 应去除", headText.contains("x:xmpmeta"))
        assertFalse("IPTC 应去除", headText.contains("Photoshop IPTC"))
        assertFalse("C2PA 应去除", headText.contains("jumbf"))
        assertFalse("COM 应去除", headText.contains("editor comment"))
        // ICC 保留
        assertTrue("ICC APP2 应保留", hasMarker(after, 0xE2))
        // 摘要
        val s = r.removedSummary
        assertTrue(s.contains("XMP")); assertTrue(s.contains("IPTC")); assertTrue(s.contains("C2PA"))
        assertTrue(s.contains("注释")); assertTrue(s.contains("MakerNotes"))
        assertTrue(s.contains("缩略图")); assertTrue(s.contains("GPS 定位"))
        assertTrue(s.contains("Software"))
        assertFalse(s.contains("ICC 色彩配置"))
        assertTrue(r.savedBytes > 0)
    }

    @Test
    fun `净化_JPEG_OVERWRITE_原图进回收站可逆_产物落原路径`() = runBlocking {
        val src = File(workDir, "over.jpg")
        src.writeBytes(buildPollutedJpeg())
        val item = insertItem(src, Categories.PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.OVERWRITE)

        assertTrue(r.success)
        assertEquals(src.path, r.outputPath)
        val after = src.readBytes()
        // 像素零改动：assertEquals 对 ByteArray 比较引用，必须用 assertArrayEquals
        val beforePixels = jpegPixels(buildPollutedJpeg()); val afterPixels = jpegPixels(after)
        assertNotNull("原图像素段定位失败", beforePixels)
        assertNotNull("产物像素段定位失败", afterPixels)
        assertArrayEquals(beforePixels, afterPixels)
        assertFalse(containsBytes(after, byteArrayOf(0x7C.toByte(), 0x92.toByte())))
        // 原图已进回收站（行 trashed=1，文件在新回收站目录）
        val trashed = db.mediaDao().getTrashed()
        assertEquals(1, trashed.size)
        assertEquals(item.id, trashed[0].id)
        assertTrue(trashed[0].trashed)
        val trashedFile = File(trashed[0].path)
        assertTrue(trashedFile.exists())
        assertEquals(buildPollutedJpeg().size.toLong(), trashedFile.length())
    }

    @Test
    fun `净化_JPEG_keepGps与keepThumbnail开关_当前实现恒去除`() = runBlocking {
        // §9.3 偏差：开关为接口预留，ExifRebuilder 不提取原 GPS/IFD1 字节 → 产物恒不含 GPS/缩略图
        val src = File(workDir, "keep.jpg")
        src.writeBytes(buildPollutedJpeg())
        val item = insertItem(src, Categories.PHOTO)

        val r = pipeline.sanitize(
            item, SanitizePipeline.Options(keepGps = true, keepThumbnail = true),
            SanitizeOutputMode.SAVE_AS
        )
        assertTrue(r.success)
        val after = File(r.outputPath!!).readBytes()
        val exif = ExifInterface(r.outputPath!!)
        assertNull("当前实现恒去 GPS", runCatching { exif.latLong }.getOrNull())
        // EXIF APP1 仍在（白名单字段保留），但 TIFF 内无 0x8825(GPS 指针)、IFD1 next=0
        val range = exifApp1Range(after)
        assertNotNull("EXIF APP1 仍在", range)
        assertFalse("keepGps=true 仍无 GPS IFD（偏差）", tiffHasTag(range!!.second, 0x8825))
        assertFalse("keepThumbnail=true 仍无 IFD1（偏差）", tiffHasIfd1(range.second))
        // 但 XMP/IPTC/COM 段仍去除
        val headText = String(after.copyOfRange(0, minOf(after.size, 512 * 1024)), Charsets.ISO_8859_1)
        assertFalse(headText.contains("x:xmpmeta"))
    }

    @Test
    fun `净化_PNG_去文本与eXIf_chunk_IDAT逐字节一致`() = runBlocking {
        val src = File(workDir, "dirty.png")
        val bytes = buildPollutedPng()
        src.writeBytes(bytes)
        val item = insertItem(src, Categories.PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)

        assertTrue(r.success)
        val after = File(r.outputPath!!).readBytes()
        assertArrayEquals(pngChunkData(bytes, "IDAT"), pngChunkData(after, "IDAT"))
        val types = chunkTypes(after)
        assertFalse(types.contains("tEXt"))
        assertFalse(types.contains("eXIf"))
        assertTrue(types.containsAll(listOf("IHDR", "IDAT", "IEND")))
        assertTrue(r.removedSummary.contains("文本元数据"))
        assertTrue(r.savedBytes > 0)
    }

    @Test
    fun `净化_WebP_去EXIF与XMP_chunk_VP8逐字节一致`() = runBlocking {
        val src = File(workDir, "dirty.webp")
        val bytes = buildPollutedWebp()
        src.writeBytes(bytes)
        val item = insertItem(src, Categories.PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)

        assertTrue(r.success)
        val after = File(r.outputPath!!).readBytes()
        assertArrayEquals(webpChunkData(bytes, "VP8 "), webpChunkData(after, "VP8 "))
        val types = webpChunkTypes(after)
        assertFalse(types.contains("EXIF"))
        assertFalse(types.contains("XMP "))
        assertTrue(types.contains("VP8 "))
        assertTrue(r.savedBytes > 0)
    }

    @Test
    fun `净化_live图_保留GCamera_XMP与尾部MP4`() = runBlocking {
        val (bytes, mp4) = buildLiveJpeg()
        val src = File(workDir, "live.jpg")
        src.writeBytes(bytes)
        val item = insertItem(src, Categories.LIVE_PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)

        assertTrue(r.error ?: "live 净化返回 success=false", r.success)
        val after = File(r.outputPath!!).readBytes()
        // GCamera XMP APP1 仍在
        val headText = String(after.copyOfRange(0, minOf(after.size, 512 * 1024)), Charsets.ISO_8859_1)
        assertTrue("GCamera XMP 应保留", headText.contains("GCamera:MotionPhoto"))
        // 尾部 MP4 逐字节一致
        val tail = after.copyOfRange(after.size - mp4.size, after.size)
        assertArrayEquals(mp4, tail)
        // MotionPhotoParser 仍可识别动态段
        val info = MotionPhotoParser.parse(File(r.outputPath!!))
        assertNotNull("净化后 live 标记应仍可解析", info)
        assertEquals(mp4.size.toLong(), info!!.length)
        // 普通 XMP/COM 仍去除（样本无独立 XMP，断言 COM 已去）
        assertFalse(headText.contains("editor comment"))
    }

    @Test
    fun `净化_RAW与视频拒绝_不落盘不动原图`() = runBlocking {
        val raw = File(workDir, "img.arw")
        raw.writeBytes(byteArrayOf(1, 2, 3, 4))
        val rawItem = insertItem(raw, Categories.RAW)
        val r1 = pipeline.sanitize(rawItem, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)
        assertFalse(r1.success)
        assertTrue(r1.error!!.contains("RAW"))
        assertEquals(0, r1.removedSummary.size)
        assertEquals(4, raw.length())   // 原图未动
        assertFalse(File(workDir, "img_sanitized.arw").exists())

        val video = File(workDir, "v.mp4")
        video.writeBytes(byteArrayOf(9, 9))
        val r2 = pipeline.sanitizeTask(99, video.path, "mp4", Categories.VIDEO)
        assertFalse(r2.success)
        assertTrue(r2.error!!.contains("视频"))
    }

    @Test
    fun `净化_live图_移除清单不谎报XMP_GCamera混合APP1实际保留`() = runBlocking {
        // 回归（真机发现）：小米 live 图的混合 APP1 以 Adobe XMP 命名空间开头但内含 GCamera: 标记，
        // rewriter 按 live 分支保留它；SegmentInventory 必须同步分类为 GCamera 标记而非 XMP，
        // 否则 removedSummary 谎报「移除 XMP」与实际不符（方案书 §16.9 预览与实际一致要求）。
        val (bytes, _) = buildLiveJpeg()
        val src = File(workDir, "live2.jpg")
        src.writeBytes(bytes)
        val item = insertItem(src, Categories.LIVE_PHOTO)

        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)

        assertTrue(r.error ?: "live净化返回 success=false", r.success)
        assertFalse("GCamera 混合 APP1 保留，不应谎报移除 XMP", r.removedSummary.contains("XMP"))
        val after = File(r.outputPath!!).readBytes()
        val headText = String(after.copyOfRange(0, minOf(after.size, 512 * 1024)), Charsets.ISO_8859_1)
        assertTrue("GCamera XMP 应实际保留", headText.contains("GCamera:MotionPhoto"))
    }

    @Test
    fun `检测摘要_live混合APP1分类为GCamera标记而非XMP`() {
        // SegmentInventory 分类口径：含 GCamera: 标记的 APP1（即使载荷以 Adobe XMP 前缀开头）
        // 必须分类为 GCamera live 标记（OTHER），不计入 XMP。
        val (bytes, _) = buildLiveJpeg()
        val f = File(workDir, "live3.jpg")
        f.writeBytes(bytes)

        val inv = pipeline.detectSummary(f)

        assertFalse("GCamera 混合 APP1 不应分类为 XMP", inv.items.any { it.kind == SegmentInventory.Kind.XMP })
        val gcam = inv.items.filter { it.label == "GCamera live 标记" }
        assertEquals(1, gcam.size)
        assertEquals("APP1", gcam[0].markerOrChunk)
    }

    @Test
    fun `检测摘要_普通JPEG的APP3等OTHER段计入移除清单预览`() {
        // 口径一致性：rewriter 去除的 APP3/APP4/APP14 等 OTHER 段，预览清单必须如实列出，
        // 不能因 Kind.OTHER 分支兜底 null 而漏报（与 rewriter 实际动作对齐）。
        val (bytes, _) = buildLiveJpeg()   // 复用 live 样本（含 APP3/APP4 形态不可得，直接构造段流）
        // 直接构造：EXIF + APP3 + APP4 + COM + 像素
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)
        writeSeg(out, 0xE1, exifHeader() + miniTiffMake())
        writeSeg(out, 0xE3, "ALGO_COMMON".toByteArray(Charsets.US_ASCII))
        writeSeg(out, 0xE4, "XIAOMI_CUSTOMIZE".toByteArray(Charsets.US_ASCII))
        writeSeg(out, 0xEE, "Adobe".toByteArray(Charsets.US_ASCII))
        writeSeg(out, 0xFE, "comment".toByteArray())
        val sof = byteArrayOf(8, 0, 1, 1, 0x11, 0, 3, 'R'.code.toByte(), 0x11, 0, 2, 2, 0x11, 1)
        writeSeg(out, 0xC0, sof)
        writeSeg(out, 0xDB, ByteArray(67) { 0 })
        writeSeg(out, 0xC4, ByteArray(30) { 0 })
        out.write(0xFF); out.write(0xDA)
        out.write(0x00); out.write(0x0C)
        out.write(ByteArray(10))
        out.writeAll(ByteArray(64) { (0x30 + it).toByte() })
        out.write(0xFF); out.write(0xD9)
        val f = File(workDir, "app34.jpg")
        f.writeBytes(out.toByteArray())

        val inv = pipeline.detectSummary(f)
        val preview = SanitizePipeline.previewRemovals(inv, SanitizePipeline.Dispatch.JPEG, null)

        assertTrue("APP3 应计入移除预览", preview.contains("APP3"))
        assertTrue("APP4 应计入移除预览", preview.contains("APP4"))
        assertTrue("APP14 Adobe 应计入移除预览", preview.contains("APP14 Adobe"))
        assertTrue("COM 应计入移除预览", preview.contains("注释"))
    }

    @Test
    fun `净化_无EXIF的JPEG_XMP与COM仍去除`() = runBlocking {
        val src = File(workDir, "noexif.jpg")
        src.writeBytes(buildPollutedJpeg(withExif = false))
        val item = insertItem(src, Categories.PHOTO)
        val r = pipeline.sanitize(item, SanitizePipeline.Options(), SanitizeOutputMode.SAVE_AS)
        assertTrue(r.error ?: "无EXIF净化返回 success=false", r.success)
        val after = File(r.outputPath!!).readBytes()
        val headText = String(after.copyOfRange(0, minOf(after.size, 512 * 1024)), Charsets.ISO_8859_1)
        assertFalse(headText.contains("x:xmpmeta"))
        assertFalse(headText.contains("editor comment"))
        assertTrue(hasMarker(after, 0xE2))   // ICC 保留
    }

    // ---------------------------------------------------------------- 工具

    private suspend fun insertItem(file: File, category: String): MediaItem {
        val item = MediaItem(
            path = file.path, parentDir = file.parentFile!!.path, fileName = file.name,
            ext = file.extension, category = category, sizeBytes = file.length(),
            width = 1, height = 1, durationMs = 0, dateTaken = 0, dateModified = 0
        )
        val id = db.mediaDao().insertAll(listOf(item)).first()
        return db.mediaDao().getById(id)!!
    }

    private fun ByteArrayOutputStream.writeAll(b: ByteArray) { write(b, 0, b.size) }

    /** JPEG SOS 后熵编码像素段（跳过 FF00 填充与 RST，扫描至 EOI） */
    private fun jpegPixels(bytes: ByteArray): ByteArray? {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            // 注意 Byte 符号扩展：0xFF 字节 toInt() 得 -1，必须 and 0xFF 后再比
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) return null
            val marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA) {
                val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
                val dataStart = pos + 2 + segLen
                var i = dataStart
                var prevFf = false
                while (i < bytes.size) {
                    val b = bytes[i].toInt() and 0xFF
                    if (prevFf) {
                        if (b == 0xD9) return bytes.copyOfRange(dataStart, i - 1)
                        if (b == 0x00 || b in 0xD0..0xD7) { prevFf = false; i += 1; continue }
                        prevFf = b == 0xFF
                    } else prevFf = b == 0xFF
                    i += 1
                }
                return null
            }
            if (marker == 0xD9 || marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            pos += 2 + segLen
        }
        return null
    }

    /**
     * RATIONAL 字段数值断言：AndroidX 对 sTagSetForCompatibility 内字段（ExposureTime/FNumber 等）
     * 经 getAttribute 返回 Double 字符串化形态（"0.008"/"1.8"），对其他字段返回 "num/den"
     * （"35/1"）、对 SRATIONAL 返回 Double 形态。统一按数值容差比对（相对误差 < 1e-6）。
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

    private fun hasMarker(bytes: ByteArray, marker: Int): Boolean {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            // 注意 Byte 符号扩展：0xFF 字节 toInt() 得 -1，必须 and 0xFF 后再比
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) return false
            val m = bytes[pos + 1].toInt() and 0xFF
            if (m == marker) return true
            if (m == 0xDA || m == 0xD9) return false
            if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            pos += 2 + segLen
        }
        return false
    }

    /** EXIF APP1 的 TIFF 载荷区间（"Exif\0\0" 之后） */
    private fun exifApp1Range(bytes: ByteArray): Pair<IntRange, ByteArray>? {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            // 注意 Byte 符号扩展：0xFF 字节 toInt() 得 -1，必须 and 0xFF 后再比
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) return null
            val marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) return null
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { pos += 2; continue }
            val segLen = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (marker == 0xE1 && bytes.size >= pos + 10 &&
                bytes.copyOfRange(pos + 4, pos + 10).contentEquals(exifHeader())
            ) {
                val tiff = bytes.copyOfRange(pos + 10, pos + 4 + segLen)
                return Pair(pos + 10 until pos + 4 + segLen, tiff)
            }
            pos += 2 + segLen
        }
        return null
    }

    /** TIFF 内是否含某 tag（遍历 IFD0 + ExifIFD/GPS 指针 + IFD1） */
    private fun tiffHasTag(tiff: ByteArray, wantTag: Int): Boolean {
        if (tiff.size < 8) return false
        val le = tiff[0].toChar() == 'I' && tiff[1].toChar() == 'I'
        val ifd0 = u32(tiff, 4, le).toInt()
        return scanIfdForTag(tiff, le, ifd0, wantTag)
    }

    private fun scanIfdForTag(buf: ByteArray, le: Boolean, ifdOff: Int, wantTag: Int): Boolean {
        if (ifdOff <= 0 || ifdOff + 2 > buf.size) return false
        val count = u16(buf, ifdOff, le)
        var found = false
        for (i in 0 until count) {
            val e = ifdOff + 2 + i * 12
            if (e + 12 > buf.size) return found
            val tag = u16(buf, e, le)
            if (tag == wantTag) found = true
            if (tag == 0x8769 || tag == 0x8825) {
                if (scanIfdForTag(buf, le, u32(buf, e + 8, le).toInt(), wantTag)) found = true
            }
        }
        val next = u32(buf, ifdOff + 2 + count * 12, le).toInt()
        if (next > 0 && scanIfdForTag(buf, le, next, wantTag)) found = true
        return found
    }

    /** IFD1 是否存在（IFD0 next 指针非 0） */
    private fun tiffHasIfd1(tiff: ByteArray): Boolean {
        if (tiff.size < 8) return false
        val le = tiff[0].toChar() == 'I' && tiff[1].toChar() == 'I'
        val ifd0 = u32(tiff, 4, le).toInt()
        if (ifd0 + 2 > tiff.size) return false
        val count = u16(tiff, ifd0, le)
        val nextOff = ifd0 + 2 + count * 12
        if (nextOff + 4 > tiff.size) return false
        return u32(tiff, nextOff, le).toInt() > 0
    }

    private fun u16(b: ByteArray, off: Int, le: Boolean): Int =
        if (le) (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        else ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, off: Int, le: Boolean): Long =
        if (le) (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)
        else ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun pngChunkData(bytes: ByteArray, wantType: String): ByteArray? {
        var pos = 8
        while (pos + 8 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (len < 0 || pos + 12 + len > bytes.size) return null
            if (type == wantType) return bytes.copyOfRange(pos + 8, pos + 8 + len)
            pos += 12 + len
        }
        return null
    }

    private fun chunkTypes(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        var pos = 8
        while (pos + 8 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            out += String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (len < 0 || pos + 12 + len > bytes.size) break
            pos += 12 + len
        }
        return out
    }

    private fun webpChunkData(bytes: ByteArray, wantType: String): ByteArray? {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = (bytes[pos + 4].toInt() and 0xFF) or ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            if (len < 0 || pos + 8 + len > bytes.size) return null
            if (type == wantType) return bytes.copyOfRange(pos + 8, pos + 8 + len)
            pos += 8 + len + (len and 1)
        }
        return null
    }

    private fun webpChunkTypes(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = (bytes[pos + 4].toInt() and 0xFF) or ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            out += type
            if (len < 0 || pos + 8 + len > bytes.size) break
            pos += 8 + len + (len and 1)
        }
        return out
    }

    /** AppSettings 测试替身（内存态，默认 ASK + SUFFIX） */
    private class TestAppSettings : AppSettings {
        override val retentionDays: Flow<Int?> = flowOf(30)
        override fun retentionDaysSync(): Int? = 30
        override suspend fun setRetentionDays(days: Int?) {}
        override fun notificationPromptShown(): Boolean = true
        override fun markNotificationPromptShown() {}
        override fun lastExpiringNoticeAt(): Long = 0L
        override fun setLastExpiringNoticeAt(now: Long) {}
        override val sanitizeOutputMode: Flow<SanitizeOutputMode> = flowOf(SanitizeOutputMode.ASK)
        override fun sanitizeOutputModeSync(): SanitizeOutputMode = SanitizeOutputMode.ASK
        override suspend fun setSanitizeOutputMode(mode: SanitizeOutputMode) {}
        override val sanitizeSaveLocation: Flow<SanitizeSaveLocation> = flowOf(SanitizeSaveLocation.SUFFIX)
        override fun sanitizeSaveLocationSync(): SanitizeSaveLocation = SanitizeSaveLocation.SUFFIX
        override suspend fun setSanitizeSaveLocation(location: SanitizeSaveLocation) {}
        override val sanitizeKeepGps: Flow<Boolean> = flowOf(false)
        override fun sanitizeKeepGpsSync(): Boolean = false
        override suspend fun setSanitizeKeepGps(keep: Boolean) {}
        override val sanitizeKeepThumbnail: Flow<Boolean> = flowOf(false)
        override fun sanitizeKeepThumbnailSync(): Boolean = false
        override suspend fun setSanitizeKeepThumbnail(keep: Boolean) {}
    }
}
