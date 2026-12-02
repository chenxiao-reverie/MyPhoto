package com.chenxiao.myphoto.ui.components

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.worker.CompressWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 压缩启动器的共享 VM（P1/P3 共用）：模板列表 / 设置 / 任务队列。
 * 输出方式语义（对齐 UI 规格 §5）：
 * - 设置默认 = 每次询问 → 弹确认框，用户选「覆盖/另存」；
 * - 设置默认 = 覆盖/另存 → 不弹窗，直接按默认执行；
 * - 弹窗勾「记住此方式」→ 把所选落盘方式写为默认，下次不再弹窗。
 */
@HiltViewModel
class CompressLaunchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val settings: AppSettings,
    val store: CompressTaskStore,
    templateRepository: com.chenxiao.myphoto.data.repository.TemplateRepository
) : ViewModel() {

    val templates: StateFlow<List<CompressTemplate>> = templateRepository.observeCompressTemplates()
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    /** pinned 优先、其次 sortIndex：弹窗预选与“不弹窗直跑”都用它 */
    fun defaultTemplate(): CompressTemplate? = templates.value
        .sortedWith(compareByDescending<CompressTemplate> { it.pinned }.thenBy { it.sortIndex })
        .firstOrNull()

    /**
     * 入队并启动串行 Worker。
     * @param mode 必须是具体落盘方式（OVERWRITE / SAVE_AS）；ASK 不应传进来
     * @param remember true = 把 mode 设为默认输出方式（“不再提醒”）
     */
    fun launch(
        items: List<MediaItem>,
        mode: CompressOutputMode,
        remember: Boolean,
        templateId: Long?,
        templateName: String
    ) {
        if (items.isEmpty() || templateId == null) return
        if (remember && mode != CompressOutputMode.ASK) {
            viewModelScope.launch { settings.setCompressOutputMode(mode) }
        }
        val now = System.currentTimeMillis()
        val tasks = items.map { item ->
            CompressTask(
                id = now + item.id,
                sourcePath = item.path,
                fileName = item.fileName,
                mediaItemId = item.id,
                category = item.category,
                templateName = templateName,
                templateId = templateId,
                status = CompressTask.STATUS_QUEUED,
                beforeBytes = item.sizeBytes,
                outputMode = mode.store,
                createdAt = now
            )
        }
        store.enqueue(tasks)
        WorkManager.getInstance(context).enqueue(
            OneTimeWorkRequestBuilder<CompressWorker>().build()
        )
    }
}
