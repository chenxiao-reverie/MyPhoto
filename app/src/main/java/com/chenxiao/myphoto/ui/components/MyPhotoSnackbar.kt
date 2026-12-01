package com.chenxiao.myphoto.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * 轻提示（UI 规格 §5 Snackbar：底部浮出、单条、3s 自动消失、可滑动关闭）。
 * 项目令牌风格：surface 白卡 + 1px outline 细线描边、无阴影无色调、正文 textPrimary；
 * 替代 Material 默认深色 Snackbar（真机反馈「黑框」）。
 */
@Composable
fun MyPhotoSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    val ink = myPhoto()
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Surface(
            shape = ShapeTokens.card,
            color = ink.surface,
            border = BorderStroke(1.dp, ink.outline),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            Text(
                text = data.visuals.message,
                style = TypeTokens.body.copy(color = ink.textPrimary),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}
