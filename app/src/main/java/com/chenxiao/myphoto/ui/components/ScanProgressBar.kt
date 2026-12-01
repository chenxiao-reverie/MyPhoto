package com.chenxiao.myphoto.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.util.Locale

/**
 * TaskProgressBar · 扫描态（UI 规格 §5）：顶栏下 2dp 进度槽 + t.meta 计数文案。
 * M1 首扫 total 来自 walkFileTree 阶段后已知的待处理数 → 显示「正在建立索引 x / y 项」；
 * total 未知时（例如 ENQUEUED 尚未上报）退化为「x 项」。
 * 点击进 P9 任务中心（M6 实装）。
 */
@Composable
fun ScanProgressBar(scannedCount: Int, totalCount: Int) {
    val ink = myPhoto()
    val text = if (totalCount > 0) {
        "正在建立索引 ${fmt(scannedCount)} / ${fmt(totalCount)} 项"
    } else {
        "正在建立索引 ${fmt(scannedCount)} 项"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = ink.accent,
            trackColor = ink.outline
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
        }
    }
}

private fun fmt(value: Int): String = String.format(Locale.getDefault(), "%,d", value)
