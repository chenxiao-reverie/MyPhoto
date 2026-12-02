package com.chenxiao.myphoto.ui.trash

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.ui.components.BatchActionBar
import com.chenxiao.myphoto.ui.components.BatchAccentButton
import com.chenxiao.myphoto.ui.components.BatchDangerButton
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.components.MediaThumbnail
import com.chenxiao.myphoto.ui.components.MyPhotoDialog
import com.chenxiao.myphoto.ui.components.MyPhotoSnackbarHost
import com.chenxiao.myphoto.ui.components.SelectionCircle
import com.chenxiao.myphoto.ui.gallery.formatDateKey
import com.chenxiao.myphoto.ui.theme.GridTokens
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * P7 回收站（UI 规格 §4.P7，M4-T1）：
 * 顶栏「回收站」+ 右溢出「彻底清空」（二次确认）→ 列表行（缩略图 56dp + 文件名 +
 * 行 2「原路径末段 · 删除日期」+ 行尾 恢复 / 彻底删除 图标钮）→ 长按多选进 BatchActionBar
 * （「恢复」「彻底删除」双按钮）；空态「回收站是空的」。
 * 保留期横幅 / 剩余天数 / 保留期设置属 M4-T2。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(viewModel: TrashViewModel = hiltViewModel()) {
    val ink = myPhoto()
    val trashed by viewModel.items.collectAsState()
    val selectedIds by viewModel.selectedIds.collectAsState()
    val selectionMode = selectedIds.isNotEmpty()
    val snackbarHostState = remember { SnackbarHostState() }

    // 二次确认弹窗状态（Screen 持有，确认后才调 ViewModel）
    var pendingDelete by remember { mutableStateOf<List<Long>?>(null) }
    var showEmptyConfirm by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ---- 顶栏：「回收站」+ 右溢出「彻底清空」 ----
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
                Text("回收站", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menuOpen = true }, enabled = trashed.isNotEmpty()) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "更多",
                            tint = if (trashed.isEmpty()) ink.outline else ink.textSecondary
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = ink.surface
                    ) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Outlined.DeleteSweep,
                                        contentDescription = null,
                                        tint = ink.danger,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text("彻底清空", style = TypeTokens.body.copy(color = ink.danger))
                                }
                            },
                            onClick = {
                                menuOpen = false
                                showEmptyConfirm = true
                            }
                        )
                    }
                }
            }

            if (trashed.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.DeleteOutline,
                    title = "回收站是空的",
                    subtitle = "删除的文件会在这里保留 30 天"
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = SpacingTokens.pageMargin,
                        end = SpacingTokens.pageMargin,
                        top = 4.dp,
                        bottom = 16.dp
                    )
                ) {
                    items(trashed, key = { it.id }) { item ->
                        TrashRow(
                            item = item,
                            selectionMode = selectionMode,
                            selected = item.id in selectedIds,
                            onToggleSelect = { viewModel.toggleSelection(item.id) },
                            onRestore = { viewModel.restore(listOf(item.id)) },
                            onAskDelete = { pendingDelete = listOf(item.id) }
                        )
                    }
                }
            }
        }

        // ---- Snackbar（多选时上浮避开浮条）+ 多选 BatchActionBar ----
        if (selectionMode) {
            MyPhotoSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp)
            )
            BatchActionBar(
                selectedCount = selectedIds.size,
                onSelectAll = { viewModel.selectAll(trashed.map { it.id }) },
                onCancel = viewModel::clearSelection,
                modifier = Modifier.align(Alignment.BottomCenter),
                actions = {
                    Spacer(Modifier.width(4.dp))
                    BatchAccentButton(label = "恢复", onClick = { viewModel.restore(selectedIds) })
                    Spacer(Modifier.width(8.dp))
                    BatchDangerButton(
                        label = "彻底删除",
                        onClick = { pendingDelete = selectedIds.toList() }
                    )
                }
            )
        } else {
            MyPhotoSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    // ---- 二次确认弹窗 ----
    pendingDelete?.let { ids ->
        val targets = trashed.filter { it.id in ids }
        MyPhotoDialog(
            title = if (ids.size == 1) "彻底删除这个文件？" else "彻底删除 ${ids.size} 个文件？",
            text = if (ids.size == 1) {
                "「${targets.firstOrNull()?.displayName() ?: ""}」将从回收站永久删除，无法恢复。"
            } else {
                "这 ${ids.size} 个文件将从回收站永久删除，无法恢复。"
            },
            confirmLabel = "彻底删除",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                viewModel.deleteForever(ids)
            },
            onDismiss = { pendingDelete = null }
        )
    }
    if (showEmptyConfirm) {
        MyPhotoDialog(
            title = "清空回收站？",
            text = "回收站中的 ${trashed.size} 个文件将被永久删除，无法恢复。",
            confirmLabel = "清空",
            destructive = true,
            onConfirm = {
                showEmptyConfirm = false
                viewModel.emptyTrash()
            },
            onDismiss = { showEmptyConfirm = false }
        )
    }
}

/** 列表展示名：优先原文件名（移入时同名冲突会加 id 前缀） */
private fun MediaItem.displayName(): String =
    originalPath?.substringAfterLast('/') ?: fileName

/** 行 2「原路径末段」：原文件所在目录的最后一级（如 Camera / Screenshots / Raw） */
internal fun MediaItem.originalDirName(): String {
    val parent = originalPath?.let { java.io.File(it).parent } ?: parentDir
    return parent?.substringAfterLast('/') ?: ""
}

/**
 * 列表行（UI 规格 P7 §3）：缩略图 56dp + 文件名 + 行 2（原路径末段 · 删除日期）+ 行尾两图标钮。
 * 多选态行首勾选圈、点行切换；非多选态长按进入多选。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashRow(
    item: MediaItem,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onRestore: () -> Unit,
    onAskDelete: () -> Unit
) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeTokens.card)
            .background(if (selected) ink.accentWeak else Color.Transparent)
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelect() },
                onLongClick = onToggleSelect
            )
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Spacer(Modifier.width(8.dp))
            SelectionCircle(selected = selected)
            Spacer(Modifier.width(12.dp))
        }
        MediaThumbnail(
            item = item,
            modifier = Modifier
                .size(GridTokens.listThumb)
                .clip(ShapeTokens.thumb)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.displayName(),
                style = TypeTokens.body.copy(color = ink.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = listOf(item.originalDirName(), formatDateKey(item.trashedAt ?: 0))
                    .joinToString(" · "),
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRestore) {
            Icon(
                Icons.Outlined.RestoreFromTrash,
                contentDescription = "恢复",
                tint = ink.textSecondary
            )
        }
        IconButton(onClick = onAskDelete) {
            Icon(
                Icons.Outlined.DeleteForever,
                contentDescription = "彻底删除",
                tint = ink.textSecondary
            )
        }
    }
}
