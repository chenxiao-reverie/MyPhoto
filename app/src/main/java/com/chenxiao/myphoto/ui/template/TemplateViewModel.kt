package com.chenxiao.myphoto.ui.template

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.repository.TemplateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * P4 模板管理 VM（M2-T2，UI 规格 §4.P4，D18/D19）：
 * 大小筛选模板卡片 CRUD + 长按拖拽排序（onMove 即时改本地顺序，顺序请求串行落库）。
 * （v1.5：发布压缩组随压缩功能整体移除，页内 Tab 下线，单组直达。）
 */
@HiltViewModel
class TemplateViewModel @Inject constructor(
    private val repo: TemplateRepository
) : ViewModel() {

    // ---- 一次性提示（恢复默认结果等）----
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    // ---- 大小筛选组（v1.5 起唯一组）----
    private val _sizeTemplates = MutableStateFlow<List<SizeTemplate>>(emptyList())
    val sizeTemplates: StateFlow<List<SizeTemplate>> = _sizeTemplates.asStateFlow()
    private var sizePending = 0
    private val sizeOrderRequests = Channel<List<Long>>(Channel.UNLIMITED)

    fun moveSizeTemplate(from: Int, to: Int) {
        val list = _sizeTemplates.value.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        sizePending += 1
        _sizeTemplates.value = list
        sizeOrderRequests.trySend(list.map { it.id })
    }

    fun setSizePinned(id: Long, pinned: Boolean) = launch { repo.setSizePinned(id, pinned) }

    fun duplicateSizeTemplate(id: Long) = launch { repo.duplicateSizeTemplate(id) }

    fun renameSizeTemplate(id: Long, name: String) {
        if (name.isBlank()) return
        launch { repo.renameSizeTemplate(id, name) }
    }

    fun deleteSizeTemplate(id: Long) = launch { repo.deleteSizeTemplate(id) }

    fun restoreSizeDefaults() = launch {
        val n = repo.restoreSizeDefaults()
        _messages.tryEmit(if (n > 0) "已重建 $n 个内置模板（位于列表末位）" else "内置模板均已存在，无需重建")
    }

    init {
        // 拖拽落库期间不应用 DB 回流，避免列表在拖拽中回跳
        viewModelScope.launch {
            repo.observeSizeTemplates().collect { if (sizePending == 0) _sizeTemplates.value = it }
        }
        viewModelScope.launch {
            for (ids in sizeOrderRequests) {
                repo.reorderSizeTemplates(ids)
                sizePending = (sizePending - 1).coerceAtLeast(0)
            }
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
