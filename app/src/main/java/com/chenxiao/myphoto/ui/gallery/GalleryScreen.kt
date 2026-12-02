package com.chenxiao.myphoto.ui.gallery

import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.ui.components.BatchActionBar
import com.chenxiao.myphoto.ui.components.BatchAccentButton
import com.chenxiao.myphoto.ui.components.BatchDangerButton
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.components.MediaThumbnail
import com.chenxiao.myphoto.ui.components.PermissionGate
import com.chenxiao.myphoto.ui.components.ScanProgressBar
import com.chenxiao.myphoto.ui.components.MyPhotoSnackbarHost
import com.chenxiao.myphoto.ui.components.SelectionCircle
import com.chenxiao.myphoto.ui.filter.FilterSheet
import com.chenxiao.myphoto.ui.gallery.GalleryViewModel.GalleryRow
import com.chenxiao.myphoto.ui.gallery.GalleryViewModel.ScanUiState
import com.chenxiao.myphoto.ui.theme.GridTokens
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.util.Locale

/**
 * P1 相册主页（UI 规格 §4.P1）：
 * 状态条区 → 顶栏 → 模板胶囊行（M2-T4）→ 日期分组网格 → 角标体系 → 下拉刷新 → 空态/权限态；
 * 长按进多选 + BatchActionBar（M2-T3）。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onOpenDetail: (Long) -> Unit,
    onOpenFilterResult: (spec: com.chenxiao.myphoto.data.filter.FilterSpec, title: String) -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTasks: () -> Unit,
    viewModel: GalleryViewModel = androidx.hilt.navigation.compose.hiltViewModel()
) {
    val ink = myPhoto()
    val hasPermission by viewModel.hasPermission.collectAsState()
    var showFilterSheet by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    var compressItems by remember { mutableStateOf<List<com.chenxiao.myphoto.data.db.MediaItem>>(emptyList()) }
    // M7-T3 批量净化：选中项 → 检测摘要弹窗（复用 MetadataSanitizeDialog）→ 确认入队 SANITIZE
    var showSanitizeDialog by remember { mutableStateOf(false) }
    var sanitizeItems by remember { mutableStateOf<List<com.chenxiao.myphoto.data.db.MediaItem>>(emptyList()) }
    val compressScope = androidx.compose.runtime.rememberCoroutineScope()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    // ON_RESUME 权限自检：从系统授权页返回后自动检测并进入扫描（M1-T3 DoD）
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermission()
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    if (!hasPermission) {
        PermissionGate(onRecheck = viewModel::refreshPermission)
        return
    }

    val scanState by viewModel.scanState.collectAsState()
    val headerCounts by viewModel.headerCounts.collectAsState()
    val lazyItems: LazyPagingItems<GalleryRow> = viewModel.galleryRows.collectAsLazyPagingItems()
    val isScanning = scanState is ScanUiState.Running
    val selectedIds by viewModel.selectedIds.collectAsState()
    val selectionMode = selectedIds.isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ---- 顶栏 ----
            val filterActive by viewModel.filterActive.collectAsState()
            GalleryTopBar(
                filterActive = filterActive,
                onOpenFilter = { showFilterSheet = true },
                onOpenSettings = onOpenSettings,
                onOpenTasks = onOpenTasks
            )
            // ---- 状态条区（扫描中显示，完成后消失）----
            if (scanState is ScanUiState.Running) {
                val running = scanState as ScanUiState.Running
                ScanProgressBar(scannedCount = running.scanned, totalCount = running.total)
            }
            // ---- 模板胶囊行（M2-T4）：pinned 模板按 sortIndex + 「管理模板」入口 ----
            val spec by viewModel.filterSpec.collectAsState()
            val pinnedTemplates by viewModel.pinnedTemplates.collectAsState()
            TemplateCapsuleRow(
                templates = pinnedTemplates,
                activeTemplateId = spec.templateId,
                onApply = { tpl ->
                    val applied = viewModel.applyTemplate(tpl)
                    onOpenFilterResult(applied, tpl.name)
                },
                onManage = onOpenTemplates
            )

            // ---- 网格 / 空态 + 下拉增量刷新 ----
            PullToRefreshBox(
                isRefreshing = isScanning,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize()
            ) {
                val isInitialEmpty =
                    lazyItems.loadState.refresh is androidx.paging.LoadState.NotLoading &&
                        lazyItems.itemCount == 0
                if (isInitialEmpty && !isScanning) {
                    EmptyState(
                        icon = Icons.Outlined.PhotoLibrary,
                        title = "还没有建立索引",
                        subtitle = "扫描本机照片与视频后开始浏览",
                        actionLabel = "立即扫描",
                        onAction = viewModel::refresh
                    )
                } else if (lazyItems.itemCount == 0 && isScanning) {
                    // 首扫进行中且尚无数据：中央计数提示（网格展示已入库部分——首批入库即出现）
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "正在建立索引，稍候…",
                            style = TypeTokens.meta.copy(color = ink.textSecondary)
                        )
                    }
                } else {
                    MediaGrid(
                        lazyItems = lazyItems,
                        headerCounts = headerCounts,
                        selectionMode = selectionMode,
                        selectedIds = selectedIds,
                        onToggleSelect = viewModel::toggleSelection,
                        onOpenDetail = onOpenDetail
                    )
                }
            }
        }

        // ---- 多选 BatchActionBar（M2-T3）：压缩占位禁用 + 移入回收站 + 取消；溢出菜单「元数据净化」（M7-T3）----
        if (selectionMode) {
            MyPhotoSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp)
            )
            BatchActionBar(
                selectedCount = selectedIds.size,
                onSelectAll = {
                    // 全选当前已加载项（Paging 未加载部分随滚动继续勾选）
                    viewModel.selectAll(
                        lazyItems.itemSnapshotList.items
                            .filterIsInstance<GalleryRow.Cell>()
                            .map { it.item.id }
                    )
                },
                onCancel = viewModel::clearSelection,
                modifier = Modifier.align(Alignment.BottomCenter),
                actions = {
                    Spacer(Modifier.width(4.dp))
                    BatchAccentButton(
                        label = "压缩",
                        enabled = true,
                        onClick = {
                            compressScope.launch {
                                compressItems = viewModel.selectedItems()
                                showCompressDialog = compressItems.isNotEmpty()
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    BatchDangerButton(label = "移入回收站", onClick = viewModel::moveSelectedToTrash)
                },
                onOverflowSanitize = {
                    compressScope.launch {
                        sanitizeItems = viewModel.selectedItems()
                        showSanitizeDialog = sanitizeItems.isNotEmpty()
                    }
                }
            )
        } else {
            MyPhotoSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
    // ---- P2 筛选面板（M2-T1）：关闭后条件保留，tune 保持激活 ----
    if (showFilterSheet) {
        val spec by viewModel.filterSpec.collectAsState()
        val templates by viewModel.pinnedTemplates.collectAsState()
        val filterCount by viewModel.filterCount.collectAsState()
        FilterSheet(
            spec = spec,
            templates = templates,
            count = filterCount,
            onSpecChange = viewModel::updateFilterSpec,
            onReset = viewModel::resetFilter,
            onApply = {
                showFilterSheet = false
                val title = templates.firstOrNull { it.id == spec.templateId }?.name ?: "筛选结果"
                onOpenFilterResult(spec, title)
            },
            onDismiss = { showFilterSheet = false }
        )
    }
    // ---- M6 压缩确认 → 入队 ----
    if (showCompressDialog && compressItems.isNotEmpty()) {
        com.chenxiao.myphoto.ui.components.CompressLaunchDialog(
            items = compressItems,
            onDismiss = {
                showCompressDialog = false
                compressItems = emptyList()
                viewModel.clearSelectionAfterCompress()
            }
        )
    }
    // ---- M7-T3 批量净化：检测摘要弹窗（多文件聚合摘要：合并各文件检测项）→ 确认入队 ----
    if (showSanitizeDialog && sanitizeItems.isNotEmpty()) {
        var batchInventory by remember {
            mutableStateOf<com.chenxiao.myphoto.media.metadata.SegmentInventory.Inventory?>(null)
        }
        var batchWillRemove by remember { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(Unit) {
            // 聚合检测摘要（IO，首个支持格式文件的明细 + 全部文件移除项并集）
            val inv = viewModel.batchSanitizeDetect(sanitizeItems)
            batchInventory = inv.inventory
            batchWillRemove = inv.willRemove
        }
        val inv = batchInventory
        val defaultMode by viewModel.sanitizeOutputMode.collectAsState(initial = null)
        if (inv != null) {
            com.chenxiao.myphoto.ui.components.MetadataSanitizeDialog(
                fileName = "批量净化 ${sanitizeItems.size} 项",
                inventory = inv,
                willRemove = batchWillRemove,
                defaultKeepGps = false,
                defaultKeepThumbnail = false,
                defaultMode = defaultMode
                    ?: com.chenxiao.myphoto.data.settings.CompressOutputMode.ASK,
                supported = true,
                onConfirm = { keepGps, keepThumbnail, mode, remember ->
                    showSanitizeDialog = false
                    viewModel.enqueueSanitizeBatch(
                        sanitizeItems,
                        keepGps = keepGps,
                        keepThumbnail = keepThumbnail,
                        mode = mode,
                        remember = remember
                    )
                },
                onDismiss = { showSanitizeDialog = false }
            )
        }
    }
}

// ---- 模板胶囊行（UI 规格 P1 §3，M2-T4）：横向滚动高 36dp；选中态 accentWeak/accent；末尾「管理模板」----

@Composable
private fun TemplateCapsuleRow(
    templates: List<com.chenxiao.myphoto.data.db.SizeTemplate>,
    activeTemplateId: Long?,
    onApply: (com.chenxiao.myphoto.data.db.SizeTemplate) -> Unit,
    onManage: () -> Unit
) {
    val ink = myPhoto()
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = SpacingTokens.pageMargin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lazyRowItems(templates, key = { it.id }) { tpl ->
            FilterChip(
                selected = activeTemplateId == tpl.id,
                onClick = { onApply(tpl) },
                label = { Text(tpl.name, style = TypeTokens.body, maxLines = 1) },
                shape = ShapeTokens.chip,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = ink.chipBg,
                    selectedContainerColor = ink.accentWeak,
                    selectedLabelColor = ink.accent
                )
            )
        }
        item {
            AssistChip(
                onClick = onManage,
                label = { Text("管理模板", style = TypeTokens.body) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = null,
                        tint = ink.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                },
                shape = ShapeTokens.chip,
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = ink.surface,
                    labelColor = ink.textSecondary
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = ink.outline
                )
            )
        }
    }
}

// ---- 顶栏：左 t.pageTitle「相册」；右 tune（激活时 accent + 顶部 4dp 圆点）/ settings（M7）----

@Composable
private fun GalleryTopBar(
    filterActive: Boolean,
    onOpenFilter: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTasks: () -> Unit
) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SpacingTokens.pageMargin,
                end = 4.dp,
                top = 8.dp,
                bottom = 8.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("相册", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
        Spacer(Modifier.weight(1f))
        // tune：激活（存在筛选条件）时 accent + 顶部 4dp 圆点（UI 规格 P1 §2）
        Box {
            IconButton(onClick = onOpenFilter) {
                Icon(
                    Icons.Outlined.Tune,
                    contentDescription = "筛选",
                    tint = if (filterActive) ink.accent else ink.textSecondary
                )
            }
            if (filterActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .size(4.dp)
                        .background(ink.accent, androidx.compose.foundation.shape.CircleShape)
                )
            }
        }
        IconButton(onClick = onOpenTasks) {
            Icon(
                Icons.Outlined.Info,
                contentDescription = "任务中心",
                tint = ink.textSecondary
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Outlined.Settings, contentDescription = "设置", tint = ink.textSecondary)
        }
    }
}

// ---- 日期分组网格（4 列 · 间隙 2dp · 1:1）----

@Composable
private fun MediaGrid(
    lazyItems: LazyPagingItems<GalleryRow>,
    headerCounts: Map<String, Int>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onOpenDetail: (Long) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(GridTokens.GRID_COLUMNS),
        horizontalArrangement = Arrangement.spacedBy(GridTokens.gridGap),
        verticalArrangement = Arrangement.spacedBy(GridTokens.gridGap),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(
            count = lazyItems.itemCount,
            key = lazyItems.itemKey { row ->
                when (row) {
                    is GalleryRow.Header -> "h_${row.dayKey}"
                    is GalleryRow.Cell -> "c_${row.item.id}"
                }
            },
            contentType = lazyItems.itemContentType { row ->
                when (row) {
                    is GalleryRow.Header -> ROW_TYPE_HEADER
                    is GalleryRow.Cell -> ROW_TYPE_CELL
                }
            },
            span = { index ->
                when (lazyItems.peek(index)) {
                    is GalleryRow.Header -> GridItemSpan(GridTokens.GRID_COLUMNS)
                    else -> GridItemSpan(1)
                }
            }
        ) { index ->
            when (val row = lazyItems[index]) {
                is GalleryRow.Header -> DateHeaderRow(
                    dayKey = row.dayKey,
                    count = headerCounts[row.dayKey]
                )
                is GalleryRow.Cell -> MediaGridCell(
                    item = row.item,
                    selectionMode = selectionMode,
                    selected = row.item.id in selectedIds,
                    onClick = { onOpenDetail(row.item.id) },
                    onToggleSelect = { onToggleSelect(row.item.id) },
                    onLongClick = { onToggleSelect(row.item.id) }
                )
                null -> Box(Modifier.size(0.dp))
            }
        }
    }
}

private const val ROW_TYPE_HEADER = "header"
private const val ROW_TYPE_CELL = "cell"

@Composable
private fun DateHeaderRow(dayKey: String, count: Int?) {
    val ink = myPhoto()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SpacingTokens.pageMargin,
                end = SpacingTokens.pageMargin,
                top = 12.dp,
                bottom = 8.dp
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = dayHeaderTitle(dayKey),
                style = TypeTokens.section.copy(color = ink.textPrimary)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = count?.let { "${String.format(Locale.getDefault(), "%,d", it)} 项" } ?: "",
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
        }
        Text(
            text = dayHeaderSubtitle(dayKey),
            style = TypeTokens.meta.copy(color = ink.textSecondary)
        )
    }
}

// ---- 照片格：1:1 + 角标体系（LIVE 左下 / 时长右下 / RAW 右上）；多选态右上角换勾选圈（M2-T3）----

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MediaGridCell(
    item: MediaItem,
    onClick: (Long) -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val ink = myPhoto()
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(ShapeTokens.thumb)
            .background(ink.outline)   // 占位底色（§2.5：浅灰 outline）
            .combinedClickable(
                onClick = { if (selectionMode && onToggleSelect != null) onToggleSelect() else onClick(item.id) },
                onLongClick = onLongClick
            )
    ) {
        // RAW 走内嵌预览（M3-T1 RawPreviewFetcher）；提取失败降级占位图标（UI 规格 §6）
        MediaThumbnail(item = item, modifier = Modifier.fillMaxSize())
        // 左下 LIVE 角标（badgeBg 永远深底白字）
        if (item.isLive) {
            GridBadge(
                text = "LIVE",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
            )
        }
        // 多选态：未选项压暗，右上角勾选圈替代 RAW 角标
        if (selectionMode) {
            if (!selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
                )
            }
            SelectionCircle(
                selected = selected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            )
        } else if (item.category == Categories.RAW) {
            // 右上 RAW 角标
            GridBadge(
                text = "RAW",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            )
        }
        // 右下视频时长 mm:ss
        if (item.category == Categories.VIDEO && item.durationMs > 0) {
            GridBadge(
                text = formatDuration(item.durationMs),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
            )
        }
    }
}

@Composable
private fun GridBadge(text: String, modifier: Modifier = Modifier) {
    val ink = myPhoto()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(ink.badgeBg)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = TypeTokens.badge.copy(color = androidx.compose.ui.graphics.Color.White)
        )
    }
}

/** mm:ss（P1 角标 / P3 元数据行复用） */
fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}
