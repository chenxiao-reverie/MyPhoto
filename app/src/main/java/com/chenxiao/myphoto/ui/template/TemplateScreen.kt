package com.chenxiao.myphoto.ui.template

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.chenxiao.myphoto.ui.components.MyPhotoSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.Platforms
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.db.rulesSummary
import com.chenxiao.myphoto.ui.components.ConfirmDialog
import com.chenxiao.myphoto.ui.components.MyPhotoDialog
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * P4 模板管理（M2-T2，UI 规格 §4.P4，D18/D19）：
 * 顶栏（返回/标题/溢出：恢复内置模板）→ 页内 Tab「大小筛选 | 发布压缩」→ 卡片列表（长按拖拽排序）→ FAB 新建。
 */
@Composable
fun TemplateScreen(
    onBack: () -> Unit,
    onEditTemplate: (Long) -> Unit,
    onCreateTemplate: () -> Unit,
    onEditCompressTemplate: (Long) -> Unit,
    onCreateCompressTemplate: () -> Unit,
    viewModel: TemplateViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val tab by viewModel.tab.collectAsState()
    val sizeTemplates by viewModel.sizeTemplates.collectAsState()
    val compressTemplates by viewModel.compressTemplates.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<SizeTemplate?>(null) }
    var compressDeleteTarget by remember { mutableStateOf<CompressTemplate?>(null) }
    var renameTarget by remember { mutableStateOf<SizeTemplate?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ---- 顶栏 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ink.textPrimary)
                }
                Text("模板管理", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多", tint = ink.textSecondary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ink.surface) {
                        DropdownMenuItem(
                            text = { Text("恢复内置模板", style = TypeTokens.body) },
                            onClick = {
                                menuOpen = false
                                showRestore = true
                            }
                        )
                    }
                }
            }

            // ---- 页内顶 Tab ----
            val tabs = listOf(TemplateViewModel.TAB_SIZE to "大小筛选", TemplateViewModel.TAB_COMPRESS to "发布压缩")
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SpacingTokens.pageMargin, vertical = 4.dp)
            ) {
                tabs.forEachIndexed { index, (key, label) ->
                    SegmentedButton(
                        selected = tab == key,
                        onClick = { viewModel.setTab(key) },
                        shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                        label = { Text(label, style = TypeTokens.meta, maxLines = 1) }
                    )
                }
            }

            // ---- 列表 ----
            if (tab == TemplateViewModel.TAB_SIZE) {
                ReorderableTemplateList(
                    items = sizeTemplates,
                    key = { it.id },
                    onMove = viewModel::moveSizeTemplate,
                    emptyText = "还没有模板，点右下角「+」新建"
                ) { tpl, isDragging ->
                    SizeTemplateCard(
                        template = tpl,
                        isDragging = isDragging,
                        onEdit = { onEditTemplate(tpl.id) },
                        onDuplicate = { viewModel.duplicateSizeTemplate(tpl.id) },
                        onRename = { renameTarget = tpl },
                        onTogglePin = { viewModel.setSizePinned(tpl.id, !tpl.pinned) },
                        onDelete = { deleteTarget = tpl }
                    )
                }
            } else {
                ReorderableTemplateList(
                    items = compressTemplates,
                    key = { it.id },
                    onMove = viewModel::moveCompressTemplate,
                    emptyText = "还没有压缩模板"
                ) { tpl, isDragging ->
                    CompressTemplateCard(
                        template = tpl,
                        isDragging = isDragging,
                        onEdit = { onEditCompressTemplate(tpl.id) },
                        onDelete = { compressDeleteTarget = tpl },
                        onTogglePin = { viewModel.setCompressPinned(tpl.id, !tpl.pinned) }
                    )
                }
            }
        }

        // ---- FAB：当前组对应编辑器（M6-T3 起压缩组也可用）----
        FloatingActionButton(
            onClick = if (tab == TemplateViewModel.TAB_SIZE) onCreateTemplate else onCreateCompressTemplate,
            containerColor = ink.accent,
            contentColor = androidx.compose.ui.graphics.Color.White,
            shape = ShapeTokens.card,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(SpacingTokens.pageMargin)
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "新建模板")
        }

        MyPhotoSnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp)
        )
    }

    // ---- 对话框 ----
    if (showRestore) {
        val isSize = tab == TemplateViewModel.TAB_SIZE
        ConfirmDialog(
            title = "恢复内置模板",
            text = if (isSize) "将在列表末尾重建「一刻相册超限」内置模板（已存在的同名模板不受影响）。"
            else "将在列表末尾重建缺失的内置压缩模板（小红书/抖音/微信/微博/通用）。",
            confirmLabel = "恢复默认",
            onConfirm = {
                showRestore = false
                if (isSize) viewModel.restoreSizeDefaults() else viewModel.restoreCompressDefaults()
            },
            onDismiss = { showRestore = false }
        )
    }
    deleteTarget?.let { tpl ->
        MyPhotoDialog(
            title = "删除模板",
            text = "删除「${tpl.name}」后不可撤销；" +
                if (tpl.isBuiltin) "内置模板可通过右上角「恢复内置模板」重建。" else "",
            confirmLabel = "删除",
            destructive = true,
            onConfirm = {
                viewModel.deleteSizeTemplate(tpl.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }
    compressDeleteTarget?.let { tpl ->
        MyPhotoDialog(
            title = "删除压缩模板",
            text = "删除「${tpl.name}」后不可撤销；" +
                if (tpl.isBuiltin) "内置模板可通过右上角「恢复内置模板」重建。" else "",
            confirmLabel = "删除",
            destructive = true,
            onConfirm = {
                viewModel.deleteCompressTemplate(tpl.id)
                compressDeleteTarget = null
            },
            onDismiss = { compressDeleteTarget = null }
        )
    }
    renameTarget?.let { tpl ->
        var name by remember(tpl.id) { mutableStateOf(tpl.name) }
        MyPhotoDialog(
            title = "重命名模板",
            confirmLabel = "确定",
            destructive = false,
            confirmEnabled = name.isNotBlank(),
            onConfirm = {
                viewModel.renameSizeTemplate(tpl.id, name)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                singleLine = true,
                textStyle = TypeTokens.body.copy(color = ink.textPrimary),
                shape = ShapeTokens.field,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ink.accent,
                    unfocusedBorderColor = ink.outline,
                    cursorColor = ink.accent
                )
            )
        }
    }
}

// ---- 可拖拽列表（sh.calvin.reorderable，D19：长按卡片拖拽，浮起 + 让位动画）----

@Composable
private fun <T> ReorderableTemplateList(
    items: List<T>,
    key: (T) -> Long,
    onMove: (from: Int, to: Int) -> Unit,
    emptyText: String,
    itemContent: @Composable (T, Boolean) -> Unit
) {
    val ink = myPhoto()
    val haptic = LocalHapticFeedback.current
    val lazyListState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        onMove(from.index, to.index)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyText, style = TypeTokens.meta.copy(color = ink.textSecondary))
        }
        return
    }

    LazyColumn(
        state = lazyListState,
        contentPadding = PaddingValues(
            start = SpacingTokens.pageMargin,
            end = SpacingTokens.pageMargin,
            top = 8.dp,
            bottom = 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(SpacingTokens.rowGap),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = key) { item ->
            ReorderableItem(reorderState, key = key(item)) { isDragging ->
                val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "elev")
                val scale by animateFloatAsState(if (isDragging) 1.03f else 1f, label = "scale")
                Surface(
                    shape = ShapeTokens.card,
                    color = ink.surface,
                    shadowElevation = elevation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .longPressDraggableHandle()
                ) {
                    itemContent(item, isDragging)
                }
            }
        }
    }
}

// ---- 大小筛选模板卡片：名称 + 图钉 + 规则摘要 + 行尾溢出菜单 ----

@Composable
private fun SizeTemplateCard(
    template: SizeTemplate,
    isDragging: Boolean,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit
) {
    val ink = myPhoto()
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    template.name,
                    style = TypeTokens.section.copy(color = ink.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (template.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (template.pinned) "已置顶" else null,
                    tint = if (template.pinned) ink.accent else ink.outline,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                template.rulesSummary(),
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!isDragging) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作", tint = ink.textSecondary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ink.surface) {
                    DropdownMenuItem(text = { Text("编辑", style = TypeTokens.body) }, onClick = { menuOpen = false; onEdit() })
                    DropdownMenuItem(text = { Text("复制", style = TypeTokens.body) }, onClick = { menuOpen = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("重命名", style = TypeTokens.body) }, onClick = { menuOpen = false; onRename() })
                    DropdownMenuItem(
                        text = { Text(if (template.pinned) "取消置顶" else "置顶", style = TypeTokens.body) },
                        onClick = { menuOpen = false; onTogglePin() }
                    )
                    HorizontalDivider(color = ink.outline)
                    DropdownMenuItem(
                        text = { Text("删除", style = TypeTokens.body, color = ink.danger) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

// ---- 发布压缩模板卡片：平台徽标 + 名称 + 图钉 + 参数摘要；本期仅置顶操作 ----

@Composable
private fun CompressTemplateCard(
    template: CompressTemplate,
    isDragging: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit
) {
    val ink = myPhoto()
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformBadge(Platforms.labels[template.platform] ?: template.platform)
                Spacer(Modifier.width(8.dp))
                Text(
                    template.name,
                    style = TypeTokens.section.copy(color = ink.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (template.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (template.pinned) "已置顶" else null,
                    tint = if (template.pinned) ink.accent else ink.outline,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                template.rulesSummary(),
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!isDragging) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作", tint = ink.textSecondary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ink.surface) {
                    DropdownMenuItem(
                        text = { Text("编辑", style = TypeTokens.body) },
                        onClick = { menuOpen = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (template.pinned) "取消置顶" else "置顶", style = TypeTokens.body) },
                        onClick = { menuOpen = false; onTogglePin() }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", style = TypeTokens.body.copy(color = ink.danger)) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlatformBadge(label: String) {
    val ink = myPhoto()
    Box(
        modifier = Modifier
            .background(ink.accentWeak, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(label, style = TypeTokens.badge.copy(color = ink.accent))
    }
}
