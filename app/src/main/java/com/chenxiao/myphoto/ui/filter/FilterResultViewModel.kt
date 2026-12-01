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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * P3 筛选结果页 VM（M2-T1，P2 与 P6 下钻共用）：
 * 导航参数携带 FilterSpec JSON + 标题；排序切换 flatMapLatest 重建 Pager。
 */
@HiltViewModel
class FilterResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val filterRepository: FilterRepository
) : ViewModel() {

    val spec: FilterSpec = run {
        val raw = savedStateHandle.get<String>(ARG_SPEC) ?: ""
        val json = if (raw.startsWith("%")) android.net.Uri.decode(raw) else raw
        Json { ignoreUnknownKeys = true }.decodeFromString(FilterSpec.serializer(), json)
    }

    val title: String = savedStateHandle.get<String>(ARG_TITLE) ?: "筛选结果"

    /** 已选模板规则（超限判定用；模板可能被删 → rules=null 仅无 danger） */
    private val templateRules: StateFlow<List<SizeRule>?> = flow {
        emit(filterRepository.rulesFor(spec))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ---- 排序（默认大小降序）----
    private val _sort = MutableStateFlow(FilterSorts.SIZE_DESC)
    val sort: StateFlow<String> = _sort

    fun setSort(sort: String) {
        _sort.value = sort
    }

    // ---- 分页结果 ----
    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<MediaItem>> = combine(_sort, templateRules) { s, rules -> s to rules }
        .flatMapLatest { (sort, rules) -> filterRepository.paged(spec, rules, sort) }
        .cachedIn(viewModelScope)

    // ---- 摘要行「N 项 · 共 X GB」----
    val count: StateFlow<Int> = templateRules
        .flatMapLatest { rules -> filterRepository.observeCount(spec, rules) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val totalBytes: StateFlow<Long> = templateRules
        .flatMapLatest { rules ->
            filterRepository.observeTotalBytes(spec, rules).map { it ?: 0L }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** 结果行超限判定（P3：超限项大小 danger 加粗） */
    fun isOversized(item: MediaItem): Boolean {
        val loaded = templateRules.value
        return FilterQueryBuilder.isOversized(item, spec, loaded)
    }

    companion object {
        const val ARG_SPEC = "spec"
        const val ARG_TITLE = "title"
    }
}
