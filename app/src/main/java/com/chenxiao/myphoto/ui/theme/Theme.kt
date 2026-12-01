package com.chenxiao.myphoto.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

/**
 * MyPhoto 主题（UI 规格 §9）：ExtendedColors 不依赖 Material 默认色板硬编码；
 * 深色主题仅切换令牌值，布局零分支。
 */
@Composable
fun MyPhotoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val ink = if (darkTheme) DarkMyPhotoColors else LightMyPhotoColors

    // M3 色板仅作组件兜底，页面元素一律取 myPhoto().xxx 令牌
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            background = ink.bg,
            surface = ink.surface,
            primary = ink.accent,
            onPrimary = ink.bg,
            secondary = ink.accent,
            error = ink.danger
        )
    } else {
        lightColorScheme(
            background = ink.bg,
            surface = ink.surface,
            primary = ink.accent,
            onPrimary = androidx.compose.ui.graphics.Color.White,
            secondary = ink.accent,
            error = ink.danger
        )
    }

    CompositionLocalProvider(LocalMyPhotoColors provides ink) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = myPhotoTypography(ink),
            content = content
        )
    }
}

/** 取设计令牌：val ink = myPhoto() → ink.accent … */
@Composable
@ReadOnlyComposable
fun myPhoto(): MyPhotoColors = LocalMyPhotoColors.current
