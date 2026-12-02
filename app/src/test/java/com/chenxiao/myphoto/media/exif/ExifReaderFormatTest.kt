package com.chenxiao.myphoto.media.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5 EXIF 面板格式化规则（UI 规格 §5）：焦距/曝光补偿/闪光灯/白平衡/机型/GPS/快门档位 */
class ExifReaderFormatTest {

    // ---- 焦距：手机「8.6mm（等效 23mm）」；全画幅 A7C「41mm」；APS-C「27mm（等效 40mm）」

    @Test
    fun `焦距_手机_实际加等效`() {
        assertEquals("8.6mm（等效 23mm）", ExifReader.formatFocal(8.6, 23))
    }

    @Test
    fun `焦距_全画幅_实际等于等效_只显示一个`() {
        assertEquals("41mm", ExifReader.formatFocal(41.0, 41))
        assertEquals("171mm", ExifReader.formatFocal(171.0, 171))
    }

    @Test
    fun `焦距_ APS-C裁切_实际加等效`() {
        assertEquals("27mm（等效 40mm）", ExifReader.formatFocal(27.0, 40))
    }

    @Test
    fun `焦距_仅一项`() {
        assertEquals("24mm", ExifReader.formatFocal(null, 24))
        assertEquals("50mm", ExifReader.formatFocal(50.0, null))
        assertNull(ExifReader.formatFocal(null, null))
    }

    @Test
    fun `焦距_毫米小数处理`() {
        assertEquals("8.6mm", ExifReader.formatMm(8.57))
        assertEquals("12mm", ExifReader.formatMm(12.0))
        assertEquals("9mm", ExifReader.formatMm(9.04))
        assertEquals("200mm", ExifReader.formatMm(199.6))
    }

    // ---- 曝光补偿

    @Test
    fun `曝光补偿_符号与小数位`() {
        assertEquals("+0.3 EV", ExifReader.formatExposureBias(1.0 / 3))
        assertEquals("-1 EV", ExifReader.formatExposureBias(-1.0))
        assertEquals("0 EV", ExifReader.formatExposureBias(0.0))
        assertEquals("-0.7 EV", ExifReader.formatExposureBias(-2.0 / 3))
        assertNull(ExifReader.formatExposureBias(null))
    }

    // ---- 闪光灯：bit0 触发，bit4-5 模式

    @Test
    fun `闪光灯_触发与模式`() {
        assertEquals("开启", ExifReader.formatFlash(0x01))          // fired
        assertEquals("开启", ExifReader.formatFlash(0x19))          // fired + auto
        assertEquals("自动", ExifReader.formatFlash(0x30))          // auto, not fired
        assertEquals("关闭", ExifReader.formatFlash(0x20))          // off, not fired
        assertEquals("强制闪光（未触发）", ExifReader.formatFlash(0x10))
        assertEquals("关闭", ExifReader.formatFlash(0x00))          // unknown, not fired
    }

    // ---- 白平衡

    @Test
    fun `白平衡`() {
        assertEquals("自动", ExifReader.formatWhiteBalance(0))
        assertEquals("手动", ExifReader.formatWhiteBalance(1))
        assertNull(ExifReader.formatWhiteBalance(2))
    }

    // ---- 机型

    @Test
    fun `机型_Make与Model拼接_重复前缀去重`() {
        assertEquals("SONY ILCE-7C", ExifReader.formatCamera("SONY", "ILCE-7C"))
        assertEquals("Xiaomi 15 Ultra", ExifReader.formatCamera("Xiaomi", "Xiaomi 15 Ultra"))
        assertEquals("ILCE-7C", ExifReader.formatCamera(null, "ILCE-7C"))
        assertEquals("SONY", ExifReader.formatCamera("SONY", null))
        assertNull(ExifReader.formatCamera(null, null))
    }

    // ---- GPS

    @Test
    fun `GPS_五位小数与半球`() {
        assertEquals("34.80340° N, 113.62930° E", ExifReader.formatGps(34.8034, 113.6293))
        assertEquals("33.86880° S, 151.20930° W", ExifReader.formatGps(-33.8688, -151.2093))
        assertEquals("海拔 100.0 m", ExifReader.formatAltitude(100.04))
    }

    // ---- 快门档位（沿用 M1 快提的 formatShutter：分数不带 s、≥0.5s 带小数秒）

    @Test
    fun `快门_分数与秒`() {
        assertEquals("1/125", ExifReader.formatShutter(0.008))
        assertEquals("1s", ExifReader.formatShutter(1.0))
        assertEquals("2.5s", ExifReader.formatShutter(2.5))
        assertEquals("30s", ExifReader.formatShutter(30.0))
        assertNull(ExifReader.formatShutter(null))
        assertNull(ExifReader.formatShutter(0.0))
    }

    // ---- hasPhotoParams 降级判定

    @Test
    fun `hasPhotoParams_任一核心参数存在即为真`() {
        assertFalse(ExifReader.ExifFullInfo.EMPTY.hasPhotoParams)
        assertTrue(ExifReader.ExifFullInfo.EMPTY.copy(make = "SONY").hasPhotoParams)
        assertTrue(ExifReader.ExifFullInfo.EMPTY.copy(iso = 100).hasPhotoParams)
        // 仅 GPS/尺寸不算拍摄参数 → 降级为「无 EXIF」
        assertFalse(ExifReader.ExifFullInfo.EMPTY.copy(latitude = 34.8, longitude = 113.6, width = 4000).hasPhotoParams)
    }
}
