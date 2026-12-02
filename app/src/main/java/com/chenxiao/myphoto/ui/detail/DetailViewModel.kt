package com.chenxiao.myphoto.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.media.exif.ExifReader
import com.chenxiao.myphoto.media.live.LiveVideoExtractor
import com.chenxiao.myphoto.media.metadata.ExifRebuilder
import com.chenxiao.myphoto.media.metadata.SanitizePipeline
import com.chenxiao.myphoto.media.metadata.SegmentInventory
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
 * M7-T3：+ 元数据净化（检测摘要 / 执行净化，均 IO；验证失败保原文件）。
 */
@HiltViewModel
class DetailViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val liveExtractor: LiveVideoExtractor,
    private val exportJpg: com.chenxiao.myphoto.media.compress.ExportJpg,
    private val sanitizePipeline: SanitizePipeline,
    private val settings: AppSettings,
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

    // ---------------------------------------------------------------- M7-T3 元数据净化

    /** 净化检测聚合状态：分派 + 摘要 + 预判移除清单 */
    data class SanitizeDetect(
        val dispatch: SanitizePipeline.Dispatch,
        val inventory: SegmentInventory.Inventory?,
        val willRemove: List<String>
    )

    /** 当前净化目标（非 null → 弹 MetadataSanitizeDialog） */
    private val _sanitizeTarget = MutableStateFlow<MediaItem?>(null)
    val sanitizeTarget: StateFlow<MediaItem?> = _sanitizeTarget.asStateFlow()

    /** 检测结果（分派 + 摘要 + 预判移除）；UNSUPPORTED 时 inventory=null（弹窗降级态） */
    private val _sanitizeDetect = MutableStateFlow<SanitizeDetect?>(null)
    val sanitizeDetect: StateFlow<SanitizeDetect?> = _sanitizeDetect.asStateFlow()

    /** 最近一次净化结果（Snackbar 反馈用；消费后 clear） */
    private val _sanitizeResult = MutableStateFlow<SanitizePipeline.Result?>(null)
    val sanitizeResult: StateFlow<SanitizePipeline.Result?> = _sanitizeResult.asStateFlow()

    /** GPS/缩略图开关默认值（设置持久化，方案书 §16.9） */
    val sanitizeKeepGps = settings.sanitizeKeepGps
    val sanitizeKeepThumbnail = settings.sanitizeKeepThumbnail

    /** 输出方式默认（弹窗预选，复用压缩 D14 三态设置） */
    val sanitizeOutputMode = settings.compressOutputMode

    private var sanitizeJob: Job? = null

    /** 格式分派（UI 层菜单项禁用判定用） */
    fun sanitizeDispatch(item: MediaItem): SanitizePipeline.Dispatch = sanitizePipeline.dispatchOf(item)

    /** M7-T3：打开净化弹窗 = 先检测（IO）再展示摘要卡 */
    fun openSanitize(item: MediaItem) {
        _sanitizeTarget.value = item
        sanitizeJob?.cancel()
        sanitizeJob = viewModelScope.launch {
            val dispatch = sanitizePipeline.dispatchOf(item)
            if (dispatch == SanitizePipeline.Dispatch.UNSUPPORTED) {
                _sanitizeDetect.value = SanitizeDetect(dispatch, null, emptyList())
                return@launch
            }
            val inventory = withContext(Dispatchers.IO) { sanitizePipeline.detectSummary(File(item.path)) }
            val fields = if (dispatch == SanitizePipeline.Dispatch.JPEG) {
                withContext(Dispatchers.IO) { ExifRebuilder.readFields(File(item.path)) }
            } else null
            val willRemove = withContext(Dispatchers.IO) {
                SanitizePipeline.previewRemovals(inventory, dispatch, fields)
            }
            _sanitizeDetect.value = SanitizeDetect(dispatch, inventory, willRemove)
        }
    }

    fun dismissSanitize() {
        _sanitizeTarget.value = null
        _sanitizeDetect.value = null
    }

    /**
     * M7-T3：执行净化（IO）。验证失败 → success=false、原文件不动；
     * 输出方式三态复用 §16.8（requestedMode=null 时按设置默认，ASK 兜底 SAVE_AS）。
     * 成功后：覆盖模式同步索引 sizeBytes；记住此方式 → 写默认输出方式（D14 同口径）。
     */
    fun confirmSanitize(keepGps: Boolean, keepThumbnail: Boolean, mode: CompressOutputMode, remember: Boolean) {
        val item = _sanitizeTarget.value ?: return
        sanitizeJob?.cancel()
        sanitizeJob = viewModelScope.launch {
            val result = sanitizePipeline.sanitize(
                item,
                SanitizePipeline.Options(keepGps = keepGps, keepThumbnail = keepThumbnail),
                mode
            )
            if (result.success && result.outputPath != null) {
                // 覆盖模式产物落在原路径：同步索引体积
                if (result.outputPath == item.path) {
                    repository.updateSize(item.id, result.afterBytes)
                }
                if (remember) settings.setCompressOutputMode(mode)
            }
            _sanitizeResult.value = result
            _sanitizeTarget.value = null
            _sanitizeDetect.value = null
        }
    }

    fun clearSanitizeResult() { _sanitizeResult.value = null }

    /** M7-T3：净化输出方式默认（复用压缩 D14 三态设置；弹窗「记住此方式」也写这里） */
    fun sanitizeDefaultMode(): CompressOutputMode = settings.compressOutputModeSync()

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
