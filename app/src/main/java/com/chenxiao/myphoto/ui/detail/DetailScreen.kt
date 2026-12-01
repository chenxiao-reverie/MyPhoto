package com.chenxiao.myphoto.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.gallery.formatDuration
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import kotlinx.coroutines.launch

/**
 * P5 详情页（M1-T6 基础查看版）：
 * 沉浸 immersiveBg 纯黑 + 图片 fit 居中 + 手势（双击 2x / 双指 1–5x 回弹 / 缩放拖动）
 * + 左右滑 Paging（未缩放时）；JPEG/PNG/GIF 动图/WEBP/HEIC 正常显示（Coil）。
 * live 播放（M3-T3）/ 视频 ExoPlayer（M3-T4）/ 完整 EXIF 面板（M3-T5）/ more 菜单（M6）后续实装。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    itemId: Long,
    onBack: () -> Unit,
    viewModel: DetailViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val window by viewModel.window.collectAsState()
    val infoVisible by viewModel.infoSheetVisible.collectAsState()
    val zoomedPages = remember { mutableStateMapOf<Int, Boolean>() }
    val anyZoomed = zoomedPages.values.any { it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.immersiveBg)
    ) {
        val w = window
        if (w != null && w.isNotEmpty()) {
            val pagerState = rememberPagerState(
                initialPage = w.indexOfFirst { it.id == itemId }.takeIf { it >= 0 } ?: 0
            ) { w.size }

            // 页面落定：更新当前项 + 接近尽头时向更旧方向扩展窗口
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }.collect { page ->
                    viewModel.onPageSettled(page)
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !anyZoomed,   // 缩放时锁定翻页（§7）
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val item = w.getOrNull(page) ?: return@HorizontalPager
                DetailPageContent(
                    item = item,
                    onZoomStateChanged = { zoomedPages[page] = it }
                )
            }
        }

        // ---- 悬浮顶栏（渐变 scrim）----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xB2000000), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = viewModel::toggleInfoSheet) {
                    Icon(Icons.Outlined.Info, contentDescription = "信息", tint = Color.White)
                }
                // more_vert 菜单（压缩…/导出 JPG/打开方式）M6-T6 实装
            }
        }
    }

    if (infoVisible) {
        val w = window
        val current = w?.firstOrNull { it.id == viewModel.currentItemId.value }
        if (current != null) {
            FileInfoSheet(item = current, onDismiss = viewModel::dismissInfoSheet)
        }
    }
}

@Composable
private fun DetailPageContent(
    item: MediaItem,
    onZoomStateChanged: (Boolean) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        ZoomableImage(
            path = item.path,
            contentDescription = item.fileName,
            isVideo = item.category == Categories.VIDEO,
            onZoomStateChanged = onZoomStateChanged
        )
        // LIVE 徽标常显（M3-T3 接播放；M1 静帧 + 徽标）
        if (item.isLive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
                    .background(inkBadgeBg(), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    "LIVE",
                    style = TypeTokens.badge.copy(color = Color.White)
                )
            }
        }
        // 视频播放占位（M3-T4 ExoPlayer；M1 Coil 首帧 + 中央图标）
        if (item.category == Categories.VIDEO) {
            Icon(
                imageVector = Icons.Outlined.PlayCircle,
                contentDescription = "视频",
                tint = Color(0x99FFFFFF),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp)
            )
            Text(
                text = formatDuration(item.durationMs),
                style = TypeTokens.badge.copy(color = Color.White),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            )
        }
    }
}

@Composable
private fun inkBadgeBg(): Color = myPhoto().badgeBg

// ---- 文件信息 Sheet（M1 轻量版；M3-T5 升级完整 EXIF 面板）----

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun FileInfoSheet(item: MediaItem, onDismiss: () -> Unit) {
    val ink = myPhoto()
    val context = androidx.compose.ui.platform.LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ShapeTokens.sheetTop,
        containerColor = ink.surface,
        scrimColor = ink.overlayScrims
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin)
                .padding(bottom = 32.dp)
        ) {
            Text(
                item.fileName,
                style = TypeTokens.section.copy(color = ink.textPrimary),
                modifier = Modifier.padding(bottom = SpacingTokens.groupGap)
            )
            InfoRow("格式", item.ext.uppercase())
            InfoRow("大小", Format.bytes(item.sizeBytes))
            InfoRow("分辨率", Format.resolution(item.width, item.height))
            if (item.category == Categories.VIDEO && item.durationMs > 0) {
                InfoRow("时长", formatDuration(item.durationMs))
            }
            // 路径行：长按复制（§7 手势表）+ Toast「已复制」
            val clipboardManager = remember(item) {
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            clipboardManager.setPrimaryClip(
                                ClipData.newPlainText("path", item.path)
                            )
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(SpacingTokens.rowGap)
            ) {
                Text(
                    "路径",
                    style = TypeTokens.meta.copy(color = ink.textSecondary),
                    modifier = Modifier.width(64.dp)
                )
                Text(
                    item.path,
                    style = TypeTokens.body.copy(color = ink.textPrimary)
                )
            }
            Text(
                "长按路径行可复制 · 完整拍摄参数（EXIF）将在 M3 提供",
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(SpacingTokens.rowGap)
    ) {
        Text(
            label,
            style = TypeTokens.meta.copy(color = ink.textSecondary),
            modifier = Modifier.width(64.dp)
        )
        Text(value, style = TypeTokens.body.copy(color = ink.textPrimary))
    }
}
