package com.chenxiao.myphoto.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * MyPhoto 设计令牌（UI 规格 §2.1）。
 * 浅深两套成对；深色随系统切换（仅切令牌值，布局零分支）。
 * 规则：accent 一处页面只出现一种语义（选中/主操作）；
 *      大小「超限」一律 danger 加粗。
 */
data class MyPhotoColors(
    // 基底
    val bg: Color,
    val surface: Color,
    val chipBg: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    // 强调（青蓝）
    val accent: Color,
    val accentWeak: Color,
    // 危险
    val danger: Color,
    val dangerWeak: Color,
    // 沉浸与角标（永远深底白字，压在照片上，不随主题变）
    val overlayScrims: Color,
    val badgeBg: Color,
    val immersiveBg: Color,
    // 批量操作浮条（深色，不随主题变）
    val batchBarBg: Color,
    val onBatchBar: Color
)

val LightMyPhotoColors = MyPhotoColors(
    bg = Color(0xFFFAFAF7),          // 纸白微暖
    surface = Color(0xFFFFFFFF),
    chipBg = Color(0xFFF1F0EB),
    outline = Color(0xFFE5E3DD),
    textPrimary = Color(0xFF1D1C1A),
    textSecondary = Color(0xFF706E67),
    accent = Color(0xFF3E5C76),
    accentWeak = Color(0xFFE3EAF2),
    danger = Color(0xFFB3261E),
    dangerWeak = Color(0xFFF7E7E5),
    overlayScrims = Color(0x73000000),   // rgba(0,0,0,.45)
    badgeBg = Color(0x8C000000),         // rgba(0,0,0,.55)
    immersiveBg = Color(0xFF000000),
    batchBarBg = Color(0xFF26251F),
    onBatchBar = Color(0xFFF5F4F0)
)

val DarkMyPhotoColors = MyPhotoColors(
    bg = Color(0xFF131312),
    surface = Color(0xFF1D1D1B),
    chipBg = Color(0xFF2A2A27),
    outline = Color(0xFF33322E),
    textPrimary = Color(0xFFE7E5E0),
    textSecondary = Color(0xFF9C9992),
    accent = Color(0xFFA6C2DB),
    accentWeak = Color(0xFF22323F),
    danger = Color(0xFFF2B8B5),
    dangerWeak = Color(0xFF3A211F),
    overlayScrims = Color(0x73000000),
    badgeBg = Color(0x8C000000),
    immersiveBg = Color(0xFF000000),
    batchBarBg = Color(0xFF26251F),
    onBatchBar = Color(0xFFF5F4F0)
)

val LocalMyPhotoColors = staticCompositionLocalOf { LightMyPhotoColors }
