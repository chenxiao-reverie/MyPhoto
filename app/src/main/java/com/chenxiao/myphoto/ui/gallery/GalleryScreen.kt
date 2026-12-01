package com.chenxiao.myphoto.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.components.PermissionGate
import com.chenxiao.myphoto.ui.components.ScanProgressBar
import com.chenxiao.myphoto.ui.filter.FilterSheet
import com.chenxiao.myphoto.ui.gallery.GalleryViewModel.GalleryRow
import com.chenxiao.myphoto.ui.gallery.GalleryViewModel.ScanUiState
import com.chenxiao.myphoto.ui.theme.GridTokens
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.io.File
import java.util.Locale

/**
 * P1 相册主页（UI 规格 §4.P1）：
 * 状态条区 → 顶栏 →（模板胶囊行 M2）→ 日期分组网格 → 角标体系 → 下拉刷新 → 空态/权限态。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onOpenDetail: (Long) -> Unit,
    onOpenFilterResult: (spec: com.chenxiao.myphoto.data.filter.FilterSpec, title: String) -> Unit,
    viewModel: GalleryViewModel = androidx.hilt.navigation.compose.hiltViewModel()
) {
    val ink = myPhoto()
    val hasPermission by viewModel.hasPermission.collectAsState()
    var showFilterSheet by remember { mutableStateOf(false) }

    // ON_RESUME 权限自检：从系统授权页返回后自动检测并进入扫描（M1-T3 DoD）
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermission()
    }

    if (!hasPermission) {
        PermissionGate(onRecheck = viewModel::refreshPermission)
        return
    }

    val scanState by viewModel.scanState.collectAsState()
    val headerCounts by viewModel.headerCounts.collectAsState()
    val lazyItems: LazyPagingItems<GalleryRow> = viewModel.galleryRows.collectAsLazyPagingItems()
    val isScanning = scanState is ScanUiState.Running

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        // ---- 顶栏 ----
        val filterActive by viewModel.filterActive.collectAsState()
        GalleryTopBar(
            filterActive = filterActive,
            onOpenFilter = { showFilterSheet = true }
        )
        // ---- 状态条区（扫描中显示，完成后消失）----
        if (scanState is ScanUiState.Running) {
            val running = scanState as ScanUiState.Running
            ScanProgressBar(scannedCount = running.scanned, totalCount = running.total)
        }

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
                    onOpenDetail = onOpenDetail
                )
            }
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
}

// ---- 顶栏：左 t.pageTitle「相册」；右 tune（激活时 accent + 顶部 4dp 圆点）/ settings（M7）----

@Composable
private fun GalleryTopBar(filterActive: Boolean, onOpenFilter: () -> Unit) {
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
        IconButton(onClick = { /* M7-T2 设置页 */ }) {
            Icon(Icons.Outlined.Settings, contentDescription = "设置", tint = ink.textSecondary)
        }
    }
}

// ---- 日期分组网格（4 列 · 间隙 2dp · 1:1）----

@Composable
private fun MediaGrid(
    lazyItems: LazyPagingItems<GalleryRow>,
    headerCounts: Map<String, Int>,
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
                is GalleryRow.Cell -> MediaGridCell(item = row.item, onClick = onOpenDetail)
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

// ---- 照片格：1:1 + 角标体系（LIVE 左下 / 时长右下 / RAW 右上）----

@Composable
fun MediaGridCell(item: MediaItem, onClick: (Long) -> Unit) {
    val ink = myPhoto()
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(ShapeTokens.thumb)
            .background(ink.outline)   // 占位底色（§2.5：浅灰 outline）
            .clickable { onClick(item.id) }
    ) {
        if (item.category == Categories.RAW) {
            // M1-T5：RAW 嵌入预览 M3 接入（RawPreviewExtractor）；先占位图标
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = null,
                tint = ink.textSecondary,
                modifier = Modifier
                    .size(28.dp)
                    .align(Alignment.Center)
            )
        } else {
            AsyncImage(
                model = coil3.request.ImageRequest.Builder(context)
                    .data(File(item.path))
                    .build(),
                contentDescription = item.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // 左下 LIVE 角标（badgeBg 永远深底白字）
        if (item.isLive) {
            GridBadge(
                text = "LIVE",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
            )
        }
        // 右上 RAW 角标
        if (item.category == Categories.RAW) {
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
