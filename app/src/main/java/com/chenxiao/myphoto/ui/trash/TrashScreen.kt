package com.chenxiao.myphoto.ui.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * P7 回收站（M4 实装：移入/恢复/彻底删除 + 保留期 Worker）。
 * M1 骨架：顶栏 + 空态（诚实呈现当前为空）。
 */
@Composable
fun TrashScreen() {
    val ink = myPhoto()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = SpacingTokens.pageMargin, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("回收站", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
            Spacer(Modifier.weight(1f))
        }
        EmptyState(
            icon = Icons.Outlined.DeleteOutline,
            title = "回收站是空的",
            subtitle = "删除的文件会在这里保留 30 天"
        )
    }
}
