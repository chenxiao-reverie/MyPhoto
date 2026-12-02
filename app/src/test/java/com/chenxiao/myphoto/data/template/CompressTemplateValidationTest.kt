package com.chenxiao.myphoto.data.template

import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.FitModes
import com.chenxiao.myphoto.data.db.PhotoFormats
import com.chenxiao.myphoto.data.db.Platforms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** M6-T3 DoD：P4c 压缩模板校验（UI 规格 §4.P4c.6） */
class CompressTemplateValidationTest {

    private fun valid() = CompressTemplate(
        name = "小红书定制", platform = Platforms.XHS,
        photoFormat = PhotoFormats.JPEG, jpegQuality = 85,
        targetWidth = 1080, targetHeight = 0, fitMode = FitModes.SCALE, targetSizeKb = 1500,
        videoWidth = 1080, videoHeight = 1920, videoBitrateMbps = 8
    )

    @Test
    fun `合法模板无错误`() {
        assertTrue(CompressTemplateValidation.isValid(valid()))
        assertEquals(emptyList<String>(), CompressTemplateValidation.validate(valid()))
    }

    @Test
    fun `名称空白与质量越界被拒`() {
        val errors = CompressTemplateValidation.validate(valid().copy(name = "  ", jpegQuality = 96))
        assertTrue(errors.any { it.contains("名称") })
        assertTrue(errors.any { it.contains("质量") })
    }

    @Test
    fun `SCALE要求宽高至少一项大于0`() {
        val errors = CompressTemplateValidation.validate(
            valid().copy(targetWidth = 0, targetHeight = 0, fitMode = FitModes.SCALE)
        )
        assertTrue(errors.any { it.contains("SCALE") })
        // CROP 模式不受此限（仍有目标比例语义，但校验只约束 SCALE）
        assertFalse(CompressTemplateValidation.validate(
            valid().copy(targetWidth = 0, targetHeight = 0, fitMode = FitModes.CROP)
        ).any { it.contains("SCALE") })
    }

    @Test
    fun `视频启用时码率须大于等于1`() {
        val errors = CompressTemplateValidation.validate(valid().copy(videoBitrateMbps = 0))
        assertTrue(errors.any { it.contains("码率") })
        // 视频 0×0 不转码时不校验码率
        assertTrue(CompressTemplateValidation.isValid(
            valid().copy(videoWidth = 0, videoHeight = 0, videoBitrateMbps = 0)
        ))
    }

    @Test
    fun `质量下限40上限95`() {
        assertTrue(CompressTemplateValidation.isValid(valid().copy(jpegQuality = 40)))
        assertTrue(CompressTemplateValidation.isValid(valid().copy(jpegQuality = 95)))
        assertFalse(CompressTemplateValidation.isValid(valid().copy(jpegQuality = 39)))
    }
}
