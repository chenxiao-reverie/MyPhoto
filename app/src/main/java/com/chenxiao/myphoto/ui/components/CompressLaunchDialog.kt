package com.chenxiao.myphoto.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.worker.CompressWorker

/**
 * 压缩启动器（M6-T4/T5）：批量选中项点击「压缩」→ 输出方式/模板确认 → 任务入队 + 启动 Worker。
 * 宿主只需提供选中 MediaItem；模板/设置/队列由共享 VM（CompressLaunchViewModel）提供，P1/P3 共用。
 */
@Composable
fun CompressLaunchDialog(
    items: List<MediaItem>,
    onDismiss: () -> Unit,
    vm: CompressLaunchViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val configuredMode by vm.settings.compressOutputMode.collectAsState(initial = CompressOutputMode.ASK)
    val templates by vm.templates.collectAsState()

    CompressConfirmDialog(
        templates = templates,
        defaultMode = configuredMode,
        onConfirm = { mode, remember, templateId ->
            if (remember && mode != CompressOutputMode.ASK) vm.rememberMode(mode)
            val now = System.currentTimeMillis()
            val tasks = items.map { item ->
                CompressTask(
                    id = now + item.id,
                    sourcePath = item.path,
                    fileName = item.fileName,
                    mediaItemId = item.id,
                    category = item.category,
                    templateName = templates.firstOrNull { it.id == templateId }?.name ?: "默认模板",
                    templateId = templateId ?: templates.firstOrNull()?.id ?: 0L,
                    status = CompressTask.STATUS_QUEUED,
                    beforeBytes = item.sizeBytes,
                    outputMode = mode.store,
                    createdAt = now
                )
            }
            vm.store.enqueue(tasks)
            WorkManager.getInstance(context).enqueue(
                OneTimeWorkRequestBuilder<CompressWorker>().build()
            )
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

/** 供宿主判断是否有可用模板（空模板时压缩按钮置灰） */
@Composable
fun rememberHasCompressTemplates(): Boolean {
    val vm: CompressLaunchViewModel = hiltViewModel()
    val templates by vm.templates.collectAsState()
    return templates.isNotEmpty()
}
