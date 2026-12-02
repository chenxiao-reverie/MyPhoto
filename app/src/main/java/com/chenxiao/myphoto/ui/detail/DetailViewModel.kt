package com.chenxiao.myphoto.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.media.exif.ExifReader
import com.chenxiao.myphoto.media.live.LiveVideoExtractor
import com.chenxiao.myphoto.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * 详情页 VM（P5）：窗口式相邻加载（预加载相邻 2 张，滑到边缘再扩展）。
 * 窗口顺序 = 网格顺序（dateTaken DESC，新 → 旧）：向右滑 = 更早。
 * M3：+ EXIF 面板全量读取（IO）、live 视频段提取（IO）；播放器生命周期留在 Composable。
 */
@HiltViewModel
class DetailViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val liveExtractor: LiveVideoExtractor,
    private val exportJpg: com.chenxiao.myphoto.media.compress.ExportJpg,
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

    private val _exif = MutableStateFlow(ExifUiState())
    val exif: StateFlow<ExifUiState> = _exif.asStateFlow()
    private var exifJob: Job? = null

    init {
        viewModelScope.launch { loadInitialWindow() }
    }

    // ---------------------------------------------------------------- 窗口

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

    private var extendJobOlder: Job? = null
    private var extendJobNewer: Job? = null

    /** 页面落定：更新当前项；接近更旧尽头时扩展（append 不影响页码；prepend 扩展随 Pager 化另行处理） */
    fun onPageSettled(page: Int) {
        val w = _window.value ?: return
        w.getOrNull(page)?.let { item ->
            _currentItemId.value = item.id
            if (_infoSheetVisible.value) loadExif(item.id)
        }
        if (page >= w.size - 2) extendOlder()
    }

    // ---------------------------------------------------------------- EXIF 面板（M3-T5）

    /** 顶栏 info 按钮：打开时按当前页读取；关闭即收起 */
    fun toggleInfoSheet() {
        val open = !_infoSheetVisible.value
        _infoSheetVisible.value = open
        if (open) loadExif(_currentItemId.value)
    }

    fun dismissInfoSheet() {
        _infoSheetVisible.value = false
    }

    /** live 播放前置：按 offset/length 提取 MP4 到 cache（IO）；失败返回 null → 调用方停留在静帧 */
    suspend fun prepareLiveVideo(item: MediaItem): File? = liveExtractor.extract(item)

    /** M6-T6：RAW 内嵌预览分辨率（供确认弹窗明示） */
    fun rawPreviewSize(item: MediaItem): String? =
        exportJpg.previewSize(item.path)?.let { (w, h) -> "${w}×${h}" }

    /** M6-T6：RAW 导出 JPG（q90） */
    suspend fun exportRawJpg(item: MediaItem, outFile: File) = exportJpg.export(item.path, outFile)

    private fun loadExif(itemId: Long) {
        exifJob?.cancel()
        _exif.update { ExifUiState(itemId = itemId, loading = true) }
        exifJob = viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                val item = repository.getItem(itemId) ?: return@withContext null
                ExifReader.readFullExif(File(item.path))
            }
            // 翻页会取消旧任务；此处再校验 itemId 防止旧结果覆盖新页
            _exif.update { if (it.itemId == itemId) ExifUiState(itemId, loading = false, info = info) else it }
        }
    }
}
