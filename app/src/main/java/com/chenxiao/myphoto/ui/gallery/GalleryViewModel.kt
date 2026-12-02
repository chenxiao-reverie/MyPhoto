package com.chenxiao.myphoto.ui.gallery

import android.content.Context
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.ExperimentalPagingApi
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.filter.FilterQueryBuilder
import com.chenxiao.myphoto.data.filter.FilterSpec
import com.chenxiao.myphoto.data.repository.FilterRepository
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.scanner.ScanScheduler
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.media.metadata.ExifRebuilder
import com.chenxiao.myphoto.media.metadata.SanitizePipeline
import com.chenxiao.myphoto.media.metadata.SegmentInventory
import com.chenxiao.myphoto.worker.ScanWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * 相册主页 VM（P1）：权限态 / 扫描进度 / 日期分组网格 / 底栏回收站圆点 /
 * 筛选条件（M2-T1）/ 批量多选（M2-T3）/ 胶囊行一键应用（M2-T4）。
 * M7-T3：+ 批量元数据净化（入队 SANITIZE 走 CompressWorker 串行队列）。
 */
@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val filterRepository: FilterRepository,
    private val trashRepository: TrashRepository,
    private val scanScheduler: ScanScheduler,
    private val taskStore: CompressTaskStore,
    private val sanitizePipeline: SanitizePipeline,
    private val settings: com.chenxiao.myphoto.data.settings.AppSettings,
    @ApplicationContext private val appContext: Context,
    workManager: WorkManager
) : ViewModel() {

    /** 网格行模型：分组头（全宽）+ 照片格 */
    sealed interface GalleryRow {
        data class Header(val dayKey: String) : GalleryRow
        data class Cell(val item: MediaItem) : GalleryRow
    }

    /** 扫描 UI 状态（P1 状态条区） */
    sealed interface ScanUiState {
        data object Idle : ScanUiState
        data class Running(val scanned: Int, val total: Int) : ScanUiState
    }

    // ---- 权限（M1-T3）----
    private val _hasPermission = MutableStateFlow(Environment.isExternalStorageManager())
    val hasPermission: StateFlow<Boolean> = _hasPermission

    // ---- 扫描进度（M1-T4，WorkInfo progress）----
    val scanState: StateFlow<ScanUiState> = workManager
        .getWorkInfosForUniqueWorkFlow(ScanScheduler.UNIQUE_SCAN)
        .map { infos -> infos.firstOrNull() }
        .map { info ->
            when {
                info == null -> ScanUiState.Idle
                info.state == WorkInfo.State.RUNNING -> {
                    val scanned = info.progress.getInt(ScanWorker.KEY_SCANNED, -1)
                    val total = info.progress.getInt(ScanWorker.KEY_PROCESSING_TOTAL, -1)
                    ScanUiState.Running(
                        scanned = scanned.takeIf { it >= 0 } ?: 0,
                        total = total.takeIf { it >= 0 } ?: 0
                    )
                }
                !info.state.isFinished -> ScanUiState.Running(0, 0)
                else -> ScanUiState.Idle
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanUiState.Idle)

    // ---- 底栏回收站圆点 ----
    val trashCount: StateFlow<Int> = mediaRepository.observeTrashCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // ---- 分组头计数「N 项」 ----
    val headerCounts: StateFlow<Map<String, Int>> = mediaRepository.observeDayCounts()
        .map { list -> list.associate { it.dayKey to it.cnt } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    // ---- 日期分组网格（insertSeparators 注入分组头）----
    @OptIn(ExperimentalPagingApi::class)
    val galleryRows: Flow<PagingData<GalleryRow>> =
        mediaRepository.pagedGallery()
            .map { pd -> pd.map { GalleryRow.Cell(it) as GalleryRow } }
            .map { pd ->
                pd.insertSeparators { before: GalleryRow?, after: GalleryRow? ->
                    val afterCell = after as? GalleryRow.Cell
                    val beforeCell = before as? GalleryRow.Cell
                    when {
                        afterCell != null && beforeCell == null ->
                            GalleryRow.Header(afterCell.item.dateKey())
                        afterCell != null && beforeCell != null &&
                                beforeCell.item.dateKey() != afterCell.item.dateKey() ->
                            GalleryRow.Header(afterCell.item.dateKey())
                        else -> null
                    }
                }
            }
            .cachedIn(viewModelScope)

    // ---- 筛选（M2-T1）：条件在 P2 关闭后保留，tune 保持激活 ----
    val filterSpec = MutableStateFlow(FilterSpec())

    /** P2 模板区 chips（pinned 模板按 sortIndex） */
    val pinnedTemplates: StateFlow<List<SizeTemplate>> = filterRepository.observePinnedTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 结果实时计数（防抖 300ms，UI 规格 P2 §4） */
    @OptIn(FlowPreview::class)
    val filterCount: StateFlow<Int> = filterSpec
        .debounce(300)
        .mapLatest { spec ->
            filterRepository.observeCount(spec, filterRepository.rulesFor(spec)).first()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** tune 激活点（P2 关闭后条件保留仍激活） */
    val filterActive: StateFlow<Boolean> = filterSpec
        .map { FilterQueryBuilder.isActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun updateFilterSpec(spec: FilterSpec) {
        filterSpec.value = spec
    }

    fun resetFilter() {
        filterSpec.value = FilterSpec()
    }

    /** 主页胶囊行一键应用（M2-T4，北极星 ≤2 击）：以模板为唯一条件直达 P3 */
    fun applyTemplate(template: SizeTemplate): FilterSpec {
        val spec = FilterSpec(templateId = template.id)
        filterSpec.value = spec
        return spec
    }

    // ---- 批量多选（M2-T3，UI 规格 §5 BatchActionBar）：非空即多选态 ----
    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds

    /** 一次性提示（Snackbar） */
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

    /** 移入回收站（方案书 §16.5 最小链路；失败不中断，Snackbar danger） */
    /** 批量压缩入口（M6）：取当前选中项的完整信息 */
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

    // ---- M7-T3 批量元数据净化（批量栏溢出菜单「元数据净化」）----

    /** 批量净化检测摘要（弹窗聚合卡：代表明细 + 全部文件移除项并集） */
    data class BatchDetect(
        val inventory: com.chenxiao.myphoto.media.metadata.SegmentInventory.Inventory,
        val willRemove: List<String>
    )

    /** 输出方式默认（弹窗预选，复用压缩 D14 三态设置） */
    val sanitizeOutputMode = settings.compressOutputMode

    /** 聚合检测（IO）：首个支持格式文件的明细 + 全部文件预判移除项并集 */
    suspend fun batchSanitizeDetect(items: List<MediaItem>): BatchDetect =
        withContext(Dispatchers.IO) {
            var representative: SegmentInventory.Inventory? = null
            val removed = LinkedHashSet<String>()
            for (item in items) {
                if (sanitizePipeline.dispatchOf(item) == SanitizePipeline.Dispatch.UNSUPPORTED) continue
                val inv = sanitizePipeline.detectSummary(File(item.path))
                if (representative == null) representative = inv
                val fields = if (sanitizePipeline.dispatchOf(item) == SanitizePipeline.Dispatch.JPEG) {
                    ExifRebuilder.readFields(File(item.path))
                } else null
                removed += SanitizePipeline.previewRemovals(inv, SanitizePipeline.dispatchOf(item.ext, item.category), fields)
            }
            BatchDetect(
                representative ?: SegmentInventory.Inventory(
                    SegmentInventory.Format.UNKNOWN,
                    emptyList(), false, false, false, false, false, 0L
                ),
                removed.toList()
            )
        }

    /**
     * 批量入队净化（任务类型 SANITIZE，复用 CompressWorker 串行队列，方案书 §16.9）。
     * 不支持格式（RAW/HEIC/视频/GIF 等）跳过并提示；keepGps/keepThumbnail=null → 执行时用设置默认。
     */
    fun enqueueSanitizeBatch(
        items: List<MediaItem>,
        keepGps: Boolean?,
        keepThumbnail: Boolean?,
        mode: CompressOutputMode,
        remember: Boolean
    ) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            if (remember && mode != CompressOutputMode.ASK) settings.setCompressOutputMode(mode)
            val resolved = com.chenxiao.myphoto.data.compress.CompressOutputPolicy.resolveMode(mode, settings.compressOutputModeSync())
            val now = System.currentTimeMillis()
            val supported = ArrayList<CompressTask>()
            var skipped = 0
            for (item in items) {
                if (sanitizePipeline.dispatchOf(item) == SanitizePipeline.Dispatch.UNSUPPORTED) {
                    skipped++
                    continue
                }
                supported += CompressTask(
                    id = now + item.id,
                    sourcePath = item.path,
                    fileName = item.fileName,
                    mediaItemId = item.id,
                    category = item.category,
                    type = CompressTask.TYPE_SANITIZE,
                    status = CompressTask.STATUS_QUEUED,
                    beforeBytes = item.sizeBytes,
                    outputMode = resolved.store,
                    keepGps = keepGps,
                    keepThumbnail = keepThumbnail,
                    templateName = "元数据净化",
                    createdAt = now
                )
            }
            taskStore.enqueue(supported)
            WorkManager.getInstance(appContext).enqueue(
                OneTimeWorkRequestBuilder<com.chenxiao.myphoto.worker.CompressWorker>().build()
            )
            _selectedIds.value = emptySet()
            _messages.tryEmit(
                if (skipped > 0) "已入队净化 ${supported.size} 项；跳过不支持格式 $skipped 项（RAW/HEIC/视频等）"
                else "已入队净化 ${supported.size} 项"
            )
        }
    }

    init {
        // 冷启动已授权 → 自动增量扫描（M1-T4：扫描期间 UI 可用）
        if (_hasPermission.value) scanScheduler.ensureScan()
    }

    /** PermissionGate「重新检查」/ ON_RESUME 自检：授权后自动进入扫描（M1-T3 DoD） */
    fun refreshPermission() {
        val wasGranted = _hasPermission.value
        _hasPermission.value = Environment.isExternalStorageManager()
        if (!wasGranted && _hasPermission.value) {
            scanScheduler.ensureScan()
        }
    }

    /** 下拉增量刷新（P1 §7 手势表） */
    fun refresh() {
        scanScheduler.ensureScan()
    }

    // ---- M7-T3 批量净化（批量栏溢出菜单「元数据净化」）----

    /**
     * 批量入队净化（任务类型 SANITIZE，复用 CompressWorker 串行队列，方案书 §16.9）。
     * 不支持的格式（RAW/HEIC/视频/GIF）跳过并入 Snackbar 提示；
     * 输出方式：settings 默认（ASK 兜底 SAVE_AS，绝不静默覆盖）；GPS/缩略图开关默认值。
     */
    fun enqueueSanitize(items: List<MediaItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val mode = settings.compressOutputModeSync()
            val resolved = com.chenxiao.myphoto.data.compress.CompressOutputPolicy.resolveMode(mode, mode)
            val now = System.currentTimeMillis()
            val supported = ArrayList<CompressTask>()
            var skipped = 0
            for (item in items) {
                if (sanitizePipeline.dispatchOf(item) == SanitizePipeline.Dispatch.UNSUPPORTED) {
                    skipped++
                    continue
                }
                supported += CompressTask(
                    id = now + item.id,
                    sourcePath = item.path,
                    fileName = item.fileName,
                    mediaItemId = item.id,
                    category = item.category,
                    type = CompressTask.TYPE_SANITIZE,
                    status = CompressTask.STATUS_QUEUED,
                    beforeBytes = item.sizeBytes,
                    outputMode = resolved.store,
                    templateName = "元数据净化",
                    createdAt = now
                )
            }
            taskStore.enqueue(supported)
            WorkManager.getInstance(appContext).enqueue(
                OneTimeWorkRequestBuilder<com.chenxiao.myphoto.worker.CompressWorker>().build()
            )
            _selectedIds.value = emptySet()
            _messages.tryEmit(
                if (skipped > 0) "已入队净化 ${supported.size} 项；跳过不支持格式 $skipped 项（RAW/HEIC/视频）"
                else "已入队净化 ${supported.size} 项"
            )
        }
    }
}
