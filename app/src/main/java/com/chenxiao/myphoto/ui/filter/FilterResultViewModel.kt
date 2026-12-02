package com.chenxiao.myphoto.ui.filter

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.filter.FilterQueryBuilder
import com.chenxiao.myphoto.data.filter.FilterSorts
import com.chenxiao.myphoto.data.filter.FilterSpec
import com.chenxiao.myphoto.data.repository.FilterRepository
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.data.repository.TrashRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * P3 筛选结果页 VM（M2-T1，P2 与 P6 下钻共用）：
 * 导航参数携带 FilterSpec JSON + 标题；排序切换 flatMapLatest 重建 Pager；
 * 批量多选 + 移入回收站（M2-T3）。
 */
@HiltViewModel
class FilterResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val filterRepository: FilterRepository,
    private val trashRepository: TrashRepository,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    val spec: FilterSpec = run {
        val raw = savedStateHandle.get<String>(ARG_SPEC) ?: ""
        val json = if (raw.startsWith("%")) android.net.Uri.decode(raw) else raw
        Json { ignoreUnknownKeys = true }.decodeFromString(FilterSpec.serializer(), json)
    }

    val title: String = savedStateHandle.get<String>(ARG_TITLE) ?: "筛选结果"

    /**
     * 已选模板规则（超限判定用；模板可能被删 → template=null 仅无 danger）。
     * loaded=false 表示尚未读到 DB：此时不构建 Pager，避免先闪一屏「全部文件」再切成筛选结果
     * （真机回归：用户看到结果页未套用模板）。无模板时 loaded=true 且 template=null。
     */
    private data class Rules(val loaded: Boolean, val template: List<SizeRule>?)

    private val rules: StateFlow<Rules> = flow {
        emit(Rules(loaded = true, template = filterRepository.rulesFor(spec)))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Rules(loaded = false, template = null))

    private val loadedRules: Flow<Rules> = rules.filter { it.loaded }

    /** 模板规则已读取（空态判定前置条件，避免误闪「没有符合条件的文件」） */
    val rulesReady: StateFlow<Boolean> = rules.map { it.loaded }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // ---- 排序（默认大小降序）----
    private val _sort = MutableStateFlow(FilterSorts.SIZE_DESC)
    val sort: StateFlow<String> = _sort

    fun setSort(sort: String) {
        _sort.value = sort
    }

    // ---- 分页结果 ----
    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<MediaItem>> = combine(_sort, loadedRules) { s, r -> s to r.template }
        .flatMapLatest { (sort, template) -> filterRepository.paged(spec, template, sort) }
        .cachedIn(viewModelScope)

    // ---- 摘要行「N 项 · 共 X GB」----
    @OptIn(ExperimentalCoroutinesApi::class)
    val count: StateFlow<Int> = loadedRules
        .flatMapLatest { r -> filterRepository.observeCount(spec, r.template) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val totalBytes: StateFlow<Long> = loadedRules
        .flatMapLatest { r ->
            filterRepository.observeTotalBytes(spec, r.template).map { it ?: 0L }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** 结果行超限判定（P3：超限项大小 danger 加粗） */
    fun isOversized(item: MediaItem): Boolean {
        val loaded = rules.value.template
        return FilterQueryBuilder.isOversized(item, spec, loaded)
    }

    // ---- 批量多选（M2-T3，UI 规格 P3 §5）：长按进多选，非空即多选态 ----
    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    fun toggleSelection(id: Long) {
        _selectedIds.update { ids -> if (id in ids) ids - id else ids + id }
    }

    fun selectAll(ids: Collection<Long>) {
        _selectedIds.update { it + ids }
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    /** 批量压缩入口（M6） */
    suspend fun selectedItems(): List<com.chenxiao.myphoto.data.db.MediaItem> =
        mediaRepository.getByIds(_selectedIds.value.toList())

    fun clearSelectionAfterCompress() {
        _selectedIds.value = emptySet()
    }

    fun moveSelectedToTrash() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.moveToTrash(ids)
            _selectedIds.value = emptySet()
            _messages.tryEmit(
                when {
                    result.failed > 0 -> "无法移入回收站：${result.error ?: "未知原因"}（${result.failed} 项失败）"
                    else -> "已移入回收站 ${result.moved} 项"
                }
            )
        }
    }

    companion object {
        const val ARG_SPEC = "spec"
        const val ARG_TITLE = "title"
    }
}
