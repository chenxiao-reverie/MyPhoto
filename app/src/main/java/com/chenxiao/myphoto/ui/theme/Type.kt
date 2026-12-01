package com.chenxiao.myphoto.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 字体令牌（UI 规格 §2.2）——全部系统默认 sans，不引自定义字体。
 * t.pageTitle 22sp/w600 · t.section 14sp/w600 · t.body 13sp/w400
 * t.meta 12sp/w400 · t.badge 10sp/w500 · t.num 13sp/w600（表格数字）
 */
object TypeTokens {
    val pageTitle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.W600, lineHeight = 28.sp)
    val section = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.W600, lineHeight = 20.sp)
    val body = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.W400, lineHeight = 18.sp)
    val meta = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.W400, lineHeight = 16.sp)
    val badge = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.W500, lineHeight = 12.sp)
    val num = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.W600, lineHeight = 18.sp)
}

/** Material3 Typography 基座：把令牌映射到 M3 槽位，避免 M3 组件用错默认样式。 */
fun myPhotoTypography(ink: MyPhotoColors) = Typography(
    titleLarge = TypeTokens.pageTitle.copy(color = ink.textPrimary),
    titleMedium = TypeTokens.section.copy(color = ink.textPrimary),
    bodyLarge = TypeTokens.body.copy(color = ink.textPrimary),
    bodyMedium = TypeTokens.body.copy(color = ink.textPrimary),
    bodySmall = TypeTokens.meta.copy(color = ink.textSecondary),
    labelSmall = TypeTokens.badge.copy(color = ink.textSecondary),
    labelLarge = TypeTokens.section.copy(color = ink.textPrimary)
)
