package com.chenxiao.myphoto.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DonutLarge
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
 * P6 统计中心（M5 实装：空间占用 + 拍摄分析 Canvas 图表）。
 * M1 骨架：顶栏 + 占位空态（状态诚实，不用假数据）。
 */
@Composable
fun StatsScreen() {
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
            Text("统计中心", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
            Spacer(Modifier.weight(1f))
        }
        EmptyState(
            icon = Icons.Outlined.DonutLarge,
            title = "统计中心建设中",
            subtitle = "空间占用与拍摄分析将在 M5 里程碑提供"
        )
    }
}
