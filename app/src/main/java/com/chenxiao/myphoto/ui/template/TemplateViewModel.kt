package com.chenxiao.myphoto.ui.template

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.repository.TemplateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
 * 双组 Tab（记住上次停留组）+ 卡片 CRUD + 长按拖拽排序（onMove 即时改本地顺序，顺序请求串行落库）。
 */
@HiltViewModel
class TemplateViewModel @Inject constructor(
    private val repo: TemplateRepository,
    @ApplicationContext context: Context
) : ViewModel() {

    companion object {
        const val TAB_SIZE = "SIZE"
        const val TAB_COMPRESS = "COMPRESS"
        private const val PREFS = "myphoto_ui"
        private const val KEY_TAB = "template_tab"
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- 页内 Tab（记住上次停留的组）----
    private val _tab = MutableStateFlow(prefs.getString(KEY_TAB, TAB_SIZE) ?: TAB_SIZE)
    val tab: StateFlow<String> = _tab.asStateFlow()

    fun setTab(tab: String) {
        _tab.value = tab
        prefs.edit().putString(KEY_TAB, tab).apply()
    }

    // ---- 一次性提示（恢复默认结果等）----
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    // ---- 大小筛选组 ----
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

    // ---- 发布压缩组（本期：置顶 / 排序 / 恢复默认；编辑器属 M6-T3）----
    private val _compressTemplates = MutableStateFlow<List<CompressTemplate>>(emptyList())
    val compressTemplates: StateFlow<List<CompressTemplate>> = _compressTemplates.asStateFlow()
    private var compressPending = 0
    private val compressOrderRequests = Channel<List<Long>>(Channel.UNLIMITED)

    fun moveCompressTemplate(from: Int, to: Int) {
        val list = _compressTemplates.value.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        compressPending += 1
        _compressTemplates.value = list
        compressOrderRequests.trySend(list.map { it.id })
    }

    fun setCompressPinned(id: Long, pinned: Boolean) = launch { repo.setCompressPinned(id, pinned) }

    fun deleteCompressTemplate(id: Long) = launch {
        repo.deleteCompressTemplate(id)
        _messages.tryEmit("压缩模板已删除")
    }

    fun restoreCompressDefaults() = launch {
        val n = repo.restoreCompressDefaults()
        _messages.tryEmit(if (n > 0) "已重建 $n 个内置压缩模板（位于列表末位）" else "内置压缩模板均已存在，无需重建")
    }

    init {
        // 拖拽落库期间不应用 DB 回流，避免列表在拖拽中回跳
        viewModelScope.launch {
            repo.observeSizeTemplates().collect { if (sizePending == 0) _sizeTemplates.value = it }
        }
        viewModelScope.launch {
            repo.observeCompressTemplates().collect { if (compressPending == 0) _compressTemplates.value = it }
        }
        viewModelScope.launch {
            for (ids in sizeOrderRequests) {
                repo.reorderSizeTemplates(ids)
                sizePending = (sizePending - 1).coerceAtLeast(0)
            }
        }
        viewModelScope.launch {
            for (ids in compressOrderRequests) {
                repo.reorderCompressTemplates(ids)
                compressPending = (compressPending - 1).coerceAtLeast(0)
            }
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
