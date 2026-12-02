package com.chenxiao.myphoto.ui.trash

import android.Manifest
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.trash.TrashRetention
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
 * P7 回收站（UI 规格 §4.P7，M4-T1 + M4-T2）：
 * 顶栏「回收站」+ 右溢出「彻底清空」（二次确认）→ 保留期横幅（surface 卡「回收站文件保留 N 天，到期自动彻底删除」+
 * 「修改」→ 保留期单选对话框；临期 ≤3 天变 dangerWeak 并前置「N 个文件即将删除」）→ 列表行（缩略图 56dp +
 * 原文件名 + 行 2「原路径末段 · 删除日期 · 剩余天数（≤3 天 danger）」+ 行尾 恢复 / 彻底删除 图标钮）→
 * 长按多选进 BatchActionBar（「恢复」「彻底删除」双按钮）；空态「回收站是空的」。
 * 回收站首次有文件时请求一次 POST_NOTIFICATIONS（到期前 3 天通知依赖它）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(viewModel: TrashViewModel = hiltViewModel()) {
    val ink = myPhoto()
    val context = LocalContext.current
    val trashed by viewModel.items.collectAsState()
    val selectedIds by viewModel.selectedIds.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()
    val expiringSoon by viewModel.expiringSoon.collectAsState()
    val selectionMode = selectedIds.isNotEmpty()
    val snackbarHostState = remember { SnackbarHostState() }
    val isDebuggable = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    // 二次确认 / 保留期弹窗状态（Screen 持有，确认后才调 ViewModel）
    var pendingDelete by remember { mutableStateOf<List<Long>?>(null) }
    var showEmptyConfirm by remember { mutableStateOf(false) }
    var showRetentionDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    // 通知权限：回收站首次有文件时请求一次（Android 13+），用于到期前 3 天提醒
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(trashed.isNotEmpty()) {
        if (trashed.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && !viewModel.notificationPromptShown()) {
            viewModel.markNotificationPromptShown()
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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
                    IconButton(onClick = { menuOpen = true }, enabled = trashed.isNotEmpty() || isDebuggable) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "更多",
                            tint = if (trashed.isEmpty() && !isDebuggable) ink.outline else ink.textSecondary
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
                                        tint = if (trashed.isEmpty()) ink.outline else ink.danger,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "彻底清空",
                                        style = TypeTokens.body.copy(
                                            color = if (trashed.isEmpty()) ink.textSecondary else ink.danger
                                        )
                                    )
                                }
                            },
                            enabled = trashed.isNotEmpty(),
                            onClick = {
                                menuOpen = false
                                showEmptyConfirm = true
                            }
                        )
                        if (isDebuggable && trashed.isNotEmpty()) {
                            // 调试：回拨最早一项的移入时间，真机观察临期提醒 / 到期删除（不改文档口径，见台账 §9.3）
                            DropdownMenuItem(
                                text = { Text("调试：最早项回拨 5 天（临期）", style = TypeTokens.body.copy(color = ink.textSecondary)) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.backdateOldestBy(5)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("调试：最早项回拨 9 天（到期）", style = TypeTokens.body.copy(color = ink.textSecondary)) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.backdateOldestBy(9)
                                }
                            )
                        }
                    }
                }
            }

            if (trashed.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.DeleteOutline,
                    title = "回收站是空的",
                    subtitle = emptySubtitle(retentionDays)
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
                    item(key = "banner") {
                        RetentionBanner(
                            retentionDays = retentionDays,
                            expiringSoon = expiringSoon,
                            onEdit = { showRetentionDialog = true }
                        )
                    }
                    val now = System.currentTimeMillis()
                    items(trashed, key = { it.id }) { item ->
                        TrashRow(
                            item = item,
                            retentionDays = retentionDays,
                            now = now,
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

    // ---- 二次确认 / 保留期弹窗 ----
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
    if (showRetentionDialog) {
        RetentionDialog(
            current = retentionDays,
            onSelect = {
                showRetentionDialog = false
                viewModel.setRetentionDays(it)
            },
            onDismiss = { showRetentionDialog = false }
        )
    }
}

private fun emptySubtitle(retentionDays: Int?): String =
    if (retentionDays == null) "删除的文件会在这里永久保留，直到手动彻底删除"
    else "删除的文件会在这里保留 $retentionDays 天"

/** 列表展示名：优先原文件名（移入时同名冲突会加 id 前缀） */
private fun MediaItem.displayName(): String =
    originalPath?.substringAfterLast('/') ?: fileName

/** 行 2「原路径末段」：原文件所在目录的最后一级（如 Camera / Screenshots / Raw） */
internal fun MediaItem.originalDirName(): String {
    val parent = originalPath?.let { java.io.File(it).parent } ?: parentDir
    return parent?.substringAfterLast('/') ?: ""
}

/**
 * 保留期横幅（UI 规格 P7 §2）：surface 卡 + 1px outline；文案「回收站文件保留 N 天，到期自动彻底删除」+
 * 尾部文字钮「修改」；有文件临期（≤3 天）时底色 dangerWeak 且文案前置「N 个文件即将删除」；永久保留单独文案。
 */
@Composable
private fun RetentionBanner(
    retentionDays: Int?,
    expiringSoon: Int,
    onEdit: () -> Unit
) {
    val ink = myPhoto()
    val expiring = expiringSoon > 0
    val text = buildString {
        if (expiring) append("${expiringSoon} 个文件即将删除。")
        append(
            if (retentionDays == null) "回收站文件将永久保留，直到手动彻底删除"
            else "回收站文件保留 $retentionDays 天，到期自动彻底删除"
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = ShapeTokens.card,
        color = if (expiring) ink.dangerWeak else ink.surface,
        border = BorderStroke(1.dp, if (expiring) ink.danger.copy(alpha = 0.35f) else ink.outline)
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = TypeTokens.body.copy(color = if (expiring) ink.danger else ink.textPrimary),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onEdit) {
                Text("修改", style = TypeTokens.section.copy(color = ink.accent))
            }
        }
    }
}

/** 保留期单选对话框（方案书 §16.5：7 / 30 / 90 天 / 永久；点选即生效并关闭） */
@Composable
private fun RetentionDialog(
    current: Int?,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    MyPhotoDialog(
        title = "回收站保留期",
        text = "到期后自动彻底删除；永久保留则只在手动清空时删除。",
        confirmLabel = "完成",
        destructive = false,
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        content = {
            Column {
                AppSettings.OPTIONS.forEach { option ->
                    val selected = option == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelect(option) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = ink.accent,
                                unselectedColor = ink.outline
                            )
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            AppSettings.label(option),
                            style = TypeTokens.body.copy(color = ink.textPrimary),
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                }
            }
        }
    )
}

/**
 * 列表行（UI 规格 P7 §3）：缩略图 56dp + 原文件名 + 行 2（原路径末段 · 删除日期 · 剩余天数，≤3 天 danger）
 * + 行尾两个图标钮（恢复即时生效；彻底删除二次确认）。多选态行首勾选圈、点行切换；非多选态长按进入多选。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashRow(
    item: MediaItem,
    retentionDays: Int?,
    now: Long,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onRestore: () -> Unit,
    onAskDelete: () -> Unit
) {
    val ink = myPhoto()
    val remaining = if (retentionDays == null) null
    else TrashRetention.remainingDays(item, retentionDays, now)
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
            val metaColor = ink.textSecondary
            val remainingDanger = remaining != null && remaining <= TrashRetention.WARN_DAYS
            Text(
                text = buildAnnotatedString {
                    append("${item.originalDirName()} · ${formatDateKey(item.trashedAt ?: 0)}")
                    append(" · ")
                    withStyle(
                        SpanStyle(
                            color = if (remainingDanger) ink.danger else metaColor,
                            fontWeight = if (remainingDanger) FontWeight.SemiBold
                            else FontWeight.Normal
                        )
                    ) {
                        append(TrashRetention.remainingLabel(item, retentionDays, now))
                    }
                },
                style = TypeTokens.meta.copy(color = metaColor),
                maxLines = 2,   // 行 2 三段较长（原目录 · 删除日期 · 剩余天数），允许折成两行，保证剩余天数可见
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
