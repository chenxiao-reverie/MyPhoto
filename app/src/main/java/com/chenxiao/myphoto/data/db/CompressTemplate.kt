package com.chenxiao.myphoto.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * compress_templates（方案书 §15）。发布压缩模板：照片参数 + 视频参数。
 */
@Entity(tableName = "compress_templates")
data class CompressTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val platform: String,            // XHS | DOUYIN | WECHAT | WEIBO | GENERAL | CUSTOM
    // 照片参数
    val photoFormat: String,         // JPEG | WEBP
    val jpegQuality: Int,            // 40–95
    val targetWidth: Int,            // 0 = 不限制
    val targetHeight: Int,           // 0 = 不限制（SCALE 模式按比例适配非零边）
    val fitMode: String,             // SCALE（保比例，默认）| CROP（中心裁剪）
    val targetSizeKb: Int,           // 0 = 不做体积迭代
    // 视频参数
    val videoWidth: Int,             // 0×0 = 不转码视频；单 0 = 按该侧等比
    val videoHeight: Int,
    val videoBitrateMbps: Int,
    val videoKeepAudio: Boolean = true,
    // 通用
    val isBuiltin: Boolean = false,
    val pinned: Boolean = false,
    val sortIndex: Int = 0
)

object Platforms {
    const val XHS = "XHS"             // 小红书
    const val DOUYIN = "DOUYIN"       // 抖音
    const val WECHAT = "WECHAT"       // 微信
    const val WEIBO = "WEIBO"         // 微博
    const val GENERAL = "GENERAL"     // 通用保画质
    const val CUSTOM = "CUSTOM"       // 自定义

    val labels = mapOf(
        XHS to "小红书", DOUYIN to "抖音", WECHAT to "微信",
        WEIBO to "微博", GENERAL to "通用", CUSTOM to "自定义"
    )
}

object PhotoFormats {
    const val JPEG = "JPEG"
    const val WEBP = "WEBP"
}

object FitModes {
    const val SCALE = "SCALE"         // 保比例缩放（不改变构图，默认）
    const val CROP = "CROP"           // 中心裁剪到目标比例
}

/** 压缩模板规则摘要（P4 卡片 t.meta 文案） */
fun CompressTemplate.rulesSummary(): String {
    val photo = buildString {
        if (targetWidth > 0 || targetHeight > 0) {
            append(
                when {
                    targetWidth > 0 && targetHeight > 0 -> "${targetWidth}×$targetHeight"
                    targetWidth > 0 -> "宽 $targetWidth"
                    else -> "高 $targetHeight"
                }
            )
            append(" · ")
        }
        append(photoFormat)
        append(" q$jpegQuality")
        if (targetSizeKb > 0) append(" · ≤${targetSizeKb}KB")
    }
    val video = if (videoWidth > 0 || videoHeight > 0) {
        "视频 ${videoWidth}×$videoHeight · ${videoBitrateMbps}Mbps"
    } else {
        "视频不转码"
    }
    return "$photo ／ $video"
}
