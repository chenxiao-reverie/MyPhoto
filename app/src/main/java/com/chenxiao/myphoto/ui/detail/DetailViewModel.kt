package com.chenxiao.myphoto.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 详情页 VM（P5）：窗口式相邻加载（预加载相邻 2 张，滑到边缘再扩展）。
 * 窗口顺序 = 网格顺序（dateTaken DESC，新 → 旧）：向右滑 = 更早。
 */
@HiltViewModel
class DetailViewModel @Inject constructor(
    private val repository: MediaRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val targetItemId: Long = checkNotNull(savedStateHandle[Routes.DETAIL_ARG_ITEM_ID])

    private val _window = MutableStateFlow<List<MediaItem>?>(null)
    val window: StateFlow<List<MediaItem>?> = _window

    /** 当前项 id 在窗口中的页码（HorizontalPager 初始页） */
    val initialPage: Int
        get() = _window.value?.indexOfFirst { it.id == targetItemId }?.takeIf { it >= 0 } ?: 0

    private val _currentItemId = MutableStateFlow(targetItemId)
    val currentItemId: StateFlow<Long> = _currentItemId

    private val _infoSheetVisible = MutableStateFlow(false)
    val infoSheetVisible: StateFlow<Boolean> = _infoSheetVisible

    fun toggleInfoSheet() {
        _infoSheetVisible.value = !_infoSheetVisible.value
    }

    fun dismissInfoSheet() {
        _infoSheetVisible.value = false
    }

    init {
        viewModelScope.launch { loadInitialWindow() }
    }

    private suspend fun loadInitialWindow() {
        val current = repository.getItem(targetItemId) ?: return
        val newer = repository.getNewerNeighbors(current, limit = 2)
        val older = repository.getOlderNeighbors(current, limit = 2)
        _window.value = buildList {
            addAll(newer.asReversed())   // 远 → 近
            add(current)
            addAll(older)                // 近 → 远
        }
    }

    /** 滑到窗口头部（更旧照片方向尽头）→ 扩展更早窗口 */
    fun extendOlder() {
        val w = _window.value ?: return
        val oldest = w.lastOrNull() ?: return
        if (extendJobOlder?.isActive == true) return
        extendJobOlder = viewModelScope.launch {
            val more = repository.getOlderNeighbors(oldest, limit = 4)
            if (more.isNotEmpty()) {
                _window.value = w + more.filter { m -> w.none { it.id == m.id } }
            }
        }
    }

    /** 滑到窗口尾部（更新照片方向尽头）→ 扩展更新窗口 */
    fun extendNewer() {
        val w = _window.value ?: return
        val newest = w.firstOrNull() ?: return
        if (extendJobNewer?.isActive == true) return
        extendJobNewer = viewModelScope.launch {
            val more = repository.getNewerNeighbors(newest, limit = 4)
            if (more.isNotEmpty()) {
                _window.value = more.asReversed().filter { m -> w.none { it.id == m.id } } + w
            }
        }
    }

    private var extendJobOlder: kotlinx.coroutines.Job? = null
    private var extendJobNewer: kotlinx.coroutines.Job? = null

    fun onPageSettled(page: Int) {
        val w = _window.value ?: return
        w.getOrNull(page)?.let { _currentItemId.value = it.id }
        // M1 仅向更旧方向扩展（append 不影响页码；prepend 扩展 M3 随 Pager 化一并处理）
        if (page >= w.size - 2) extendOlder()
    }
}
