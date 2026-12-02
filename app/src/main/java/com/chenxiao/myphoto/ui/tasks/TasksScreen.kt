package com.chenxiao.myphoto.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import androidx.compose.material.icons.outlined.Assignment

/** P9 压缩任务中心（UI 规格 §4.P9，M6-T5）：进行中卡 + 结果列表 + 失败重试 + 汇总行。 */
@Composable
fun TasksScreen(
    onBack: () -> Unit,
    viewModel: TasksViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val tasks by viewModel.tasks.collectAsState()
    val current by viewModel.current.collectAsState()
    val summary = viewModel.store.summary()

    Column(Modifier.fillMaxSize().background(ink.bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = ink.textPrimary)
            }
            Text("任务中心", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { viewModel.clearFinished() }) {
                Text("清空已完成", style = TypeTokens.meta.copy(color = ink.textSecondary))
            }
        }

        if (tasks.isEmpty()) {
            EmptyState(icon = Icons.Outlined.Assignment, title = "暂无压缩任务")
            return@Column
        }

        Text(
            "本次共 ${summary.total} 项 · 成功 ${summary.done} · 失败 ${summary.failed} · 节省 ${Format.bytes(summary.savedBytes)}",
            style = TypeTokens.meta.copy(color = ink.textSecondary),
            modifier = Modifier.padding(horizontal = SpacingTokens.pageMargin, vertical = 8.dp)
        )

        LazyColumn(Modifier.padding(horizontal = SpacingTokens.pageMargin)) {
            current?.let { task ->
                item {
                    TaskRow(task, isCurrent = true, onRetry = null)
                    Spacer(Modifier.height(8.dp))
                }
            }
            items(tasks.filter { it.id != current?.id }, key = { it.id }) { task ->
                TaskRow(task, isCurrent = false, onRetry = if (task.status == CompressTask.STATUS_FAILED) {
                    { viewModel.retry(task.id) }
                } else null)
            }
        }
    }
}

@Composable
private fun TaskRow(task: CompressTask, isCurrent: Boolean, onRetry: (() -> Unit)?) {
    val ink = myPhoto()
    val status = when (task.status) {
        CompressTask.STATUS_QUEUED -> "排队中"
        CompressTask.STATUS_RUNNING -> "处理中${if (isCurrent) "（${task.templateName}）" else ""}"
        CompressTask.STATUS_SUCCESS -> "成功"
        CompressTask.STATUS_FAILED -> "失败：${task.error ?: "未知原因"}"
        else -> task.status
    }
    // M7-T4：净化结果行「已移除 XMP/IPTC/…（−38 KB）」；压缩行保持「原 → 新（省 X）」
    val resultLine = when {
        task.type == CompressTask.TYPE_SANITIZE && task.status == CompressTask.STATUS_SUCCESS -> {
            val removed = task.removedSummary.joinToString(" / ").ifEmpty { "元数据" }
            "已移除 $removed（−${Format.bytes(task.savedBytes)}）"
        }
        task.afterBytes > 0 -> {
            "${Format.bytes(task.beforeBytes)} → ${Format.bytes(task.afterBytes)}（省 ${Format.bytes(task.savedBytes)}）"
        }
        else -> status
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(task.fileName, style = TypeTokens.body.copy(color = ink.textPrimary), maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                resultLine,
                style = TypeTokens.meta.copy(
                    color = if (task.status == CompressTask.STATUS_FAILED) ink.danger else ink.textSecondary
                ),
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text("重试", style = TypeTokens.meta.copy(color = ink.accent))
                }
            }
        }
    }
}
