package com.chenxiao.myphoto.ui.filter

import kotlinx.coroutines.launch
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.filter.FilterSorts
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.components.BatchActionBar
import com.chenxiao.myphoto.ui.components.BatchAccentButton
import com.chenxiao.myphoto.ui.components.BatchDangerButton
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.components.MediaThumbnail
import com.chenxiao.myphoto.ui.components.MyPhotoSnackbarHost
import com.chenxiao.myphoto.ui.components.SelectionCircle
import com.chenxiao.myphoto.ui.gallery.MediaGridCell
import com.chenxiao.myphoto.ui.gallery.formatDateKey
import com.chenxiao.myphoto.ui.gallery.formatDuration
import com.chenxiao.myphoto.ui.theme.GridTokens
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * P3 筛选结果页（UI 规格 §4.P3，P2 与 P6 下钻共用）：
 * 顶栏（返回/标题/排序菜单/列表网格切换）→ 摘要行 → 列表（超限 danger 加粗）或网格；
 * 长按进多选 + BatchActionBar（压缩占位禁用 + 移入回收站，M2-T3）。
 */
@Composable
fun FilterResultScreen(
    onBack: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    viewModel: FilterResultViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    var gridMode by remember { mutableStateOf(false) }
    val sort by viewModel.sort.collectAsState()
    val count by viewModel.count.collectAsState()
    val totalBytes by viewModel.totalBytes.collectAsState()
    val lazyPagingItems = viewModel.items.collectAsLazyPagingItems()
    val selectedIds by viewModel.selectedIds.collectAsState()
    val selectionMode = selectedIds.isNotEmpty()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    var showCompressDialog by remember { mutableStateOf(false) }
    var compressItems by remember { mutableStateOf<List<com.chenxiao.myphoto.data.db.MediaItem>>(emptyList()) }
    val compressScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // ---- 顶栏 ----
            ResultTopBar(
                title = viewModel.title,
                gridMode = gridMode,
                sort = sort,
                onToggleMode = { gridMode = !gridMode },
                onSortChange = viewModel::setSort,
                onBack = onBack
            )
            // ---- 摘要行 ----
            Text(
                "${Format.count(count)} 项 · 共 ${Format.bytes(totalBytes)}",
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                modifier = Modifier.padding(horizontal = SpacingTokens.pageMargin, vertical = 6.dp)
            )

            val rulesReady by viewModel.rulesReady.collectAsState()
            val isInitialEmpty =
                rulesReady &&
                    lazyPagingItems.loadState.refresh is androidx.paging.LoadState.NotLoading &&
                    lazyPagingItems.itemCount == 0

            if (isInitialEmpty) {
                EmptyState(
                    icon = Icons.Outlined.SearchOff,
                    title = "没有符合条件的文件",
                    subtitle = "调整筛选条件后重试",
                    actionLabel = "调整筛选",
                    onAction = onBack
                )
            } else if (gridMode) {
                // 网格模式：4 列 + 角标同 P1，长按进多选
                LazyVerticalGrid(
                    columns = GridCells.Fixed(GridTokens.GRID_COLUMNS),
                    horizontalArrangement = Arrangement.spacedBy(GridTokens.gridGap),
                    verticalArrangement = Arrangement.spacedBy(GridTokens.gridGap),
                    contentPadding = PaddingValues(
                        start = SpacingTokens.pageMargin,
                        end = SpacingTokens.pageMargin,
                        bottom = if (selectionMode) 112.dp else 16.dp
                    ),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        count = lazyPagingItems.itemCount,
                        key = lazyPagingItems.itemKey { it.id },
                        contentType = lazyPagingItems.itemContentType { "media" }
                    ) { index ->
                        val item = lazyPagingItems[index]
                        if (item != null) {
                            MediaGridCell(
                                item = item,
                                selectionMode = selectionMode,
                                selected = item.id in selectedIds,
                                onClick = onOpenDetail,
                                onToggleSelect = { viewModel.toggleSelection(item.id) },
                                onLongClick = { viewModel.toggleSelection(item.id) }
                            )
                        }
                    }
                }
            } else {
                // 列表模式（默认）
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = SpacingTokens.pageMargin,
                        end = SpacingTokens.pageMargin,
                        bottom = if (selectionMode) 112.dp else 16.dp
                    ),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        count = lazyPagingItems.itemCount,
                        key = lazyPagingItems.itemKey { it.id },
                        contentType = lazyPagingItems.itemContentType { "media" }
                    ) { index ->
                        val item = lazyPagingItems[index]
                        if (item != null) {
                            ResultListRow(
                                item = item,
                                oversized = viewModel.isOversized(item),
                                selectionMode = selectionMode,
                                selected = item.id in selectedIds,
                                onClick = { onOpenDetail(item.id) },
                                onToggleSelect = { viewModel.toggleSelection(item.id) }
                            )
                        }
                    }
                }
            }
        }

        // ---- 多选 BatchActionBar（M2-T3）：相册来源 = 压缩（占位禁用）+ 移入回收站 ----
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
                    viewModel.selectAll(lazyPagingItems.itemSnapshotList.items.map { it.id })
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
                }
            )
        } else {
            MyPhotoSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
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
}

@Composable
private fun ResultTopBar(
    title: String,
    gridMode: Boolean,
    sort: String,
    onToggleMode: () -> Unit,
    onSortChange: (String) -> Unit,
    onBack: () -> Unit
) {
    val ink = myPhoto()
    var sortMenuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ink.textPrimary)
        }
        Text(
            title,
            style = TypeTokens.section.copy(color = ink.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        Box {
            IconButton(onClick = { sortMenuOpen = true }) {
                Icon(Icons.Outlined.Sort, contentDescription = "排序", tint = ink.textSecondary)
            }
            DropdownMenu(
                expanded = sortMenuOpen,
                onDismissRequest = { sortMenuOpen = false },
                containerColor = ink.surface
            ) {
                FilterSorts.ordered.forEach { s ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = sort == s,
                                    onCheckedChange = null,
                                    modifier = Modifier.size(20.dp),
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = ink.accent,
                                        uncheckedColor = ink.outline
                                    )
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(FilterSorts.labels[s] ?: s, style = TypeTokens.body)
                            }
                        },
                        onClick = {
                            sortMenuOpen = false
                            onSortChange(s)
                        }
                    )
                }
            }
        }
        IconButton(onClick = onToggleMode) {
            Icon(
                if (gridMode) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                contentDescription = if (gridMode) "切换为列表" else "切换为网格",
                tint = ink.textSecondary
            )
        }
    }
}

/**
 * 列表行（UI 规格 P3）：缩略图 56dp + 两行文字——
 * 行 1 文件名；行 2 元数据：大小（超项 danger 加粗）· 日期 · 格式 ·（视频）时长·分辨率。
 * 多选态行尾勾选圈（M2-T3）：点行切换勾选；非多选态长按进入多选。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ResultListRow(
    item: MediaItem,
    oversized: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeTokens.card)
            .background(if (selected) ink.accentWeak else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelect() else onClick() },
                onLongClick = onToggleSelect
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Spacer(Modifier.width(8.dp))
            SelectionCircle(selected = selected)
            Spacer(Modifier.width(12.dp))
        }
        // RAW 走内嵌预览（M3-T1）；提取失败降级占位图标
        MediaThumbnail(
            item = item,
            modifier = Modifier
                .size(GridTokens.listThumb)
                .clip(ShapeTokens.thumb)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.fileName,
                style = TypeTokens.body.copy(color = ink.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            // 元数据：大小（超限 danger 加粗）· 日期 · 格式 ·（视频）时长·分辨率
            val sizeStyle = if (oversized) TypeTokens.num.copy(color = ink.danger)
            else TypeTokens.meta.copy(color = ink.textSecondary)
            val rest = buildList {
                add(formatDateKey(item.dateTaken))
                add(item.ext.uppercase())
                if (item.category == Categories.VIDEO) {
                    if (item.durationMs > 0) add(formatDuration(item.durationMs))
                    if (item.width > 0 && item.height > 0) {
                        add(Format.resolution(item.width, item.height))
                    }
                }
            }.joinToString(" · ")
            Text(
                text = androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(
                        androidx.compose.ui.text.SpanStyle(
                            fontWeight = if (oversized) androidx.compose.ui.text.font.FontWeight.Bold
                            else androidx.compose.ui.text.font.FontWeight.Normal,
                            color = sizeStyle.color,
                            fontSize = sizeStyle.fontSize
                        )
                    ) { append(Format.bytes(item.sizeBytes)) }
                    append(" · $rest")
                },
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
