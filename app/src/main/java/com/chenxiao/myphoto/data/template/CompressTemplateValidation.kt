package com.chenxiao.myphoto.data.template

import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.FitModes

/**
 * P4c 压缩模板校验（UI 规格 §4.P4c.6）：
 * 名称非空；质量 40–95；SCALE 时宽/高至少一项 >0；码率 ≥1（仅视频启用时）。
 * 抽成纯函数便于单测，UI 行内红字提示不弹窗。
 */
object CompressTemplateValidation {

    fun validate(t: CompressTemplate): List<String> {
        val errors = mutableListOf<String>()
        if (t.name.isBlank()) errors += "名称不能为空"
        if (t.jpegQuality !in 40..95) errors += "质量须在 40–95"
        if (t.fitMode == FitModes.SCALE && t.targetWidth <= 0 && t.targetHeight <= 0) {
            errors += "SCALE 模式宽高至少一项大于 0"
        }
        val videoEnabled = t.videoWidth > 0 || t.videoHeight > 0
        if (videoEnabled && t.videoBitrateMbps < 1) errors += "视频码率须 ≥1 Mbps"
        return errors
    }

    fun isValid(t: CompressTemplate): Boolean = validate(t).isEmpty()
}
