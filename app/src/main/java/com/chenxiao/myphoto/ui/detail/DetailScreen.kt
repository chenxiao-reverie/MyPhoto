package com.chenxiao.myphoto.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.ui.components.mediaCoilModel
import com.chenxiao.myphoto.ui.components.thumbnailCacheKey
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.io.File

/**
 * P5 详情页：
 * 沉浸 immersiveBg 纯黑 + 图片 fit 居中 + 手势（双击 2x / 双指 1–5x 回弹 / 缩放拖动）
 * + 左右滑 Paging（未缩放时）；JPEG/PNG/GIF/WEBP/HEIC（Coil）、RAW 内嵌预览（M3-T1）。
 * - live 图（M3-T3）：LIVE 徽标常显 + play_circle 半透明按钮 → 圆角卡片内 ExoPlayer 自动播放，播放中按钮变 close；
 * - 视频（M3-T4）：ExoPlayer + 控制器（底部进度条 + 时长），当前页自动播放，翻走/退后台暂停；
 * - EXIF 面板（M3-T5）：顶栏 info → [ExifSheet]；more_vert 菜单（M6）后续实装。
 */
@OptIn(UnstableApi::class)
@Composable
fun DetailScreen(
    itemId: Long,
    onBack: () -> Unit,
    viewModel: DetailViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val window by viewModel.window.collectAsState()
    val infoVisible by viewModel.infoSheetVisible.collectAsState()
    val exifState by viewModel.exif.collectAsState()
    val currentItemId by viewModel.currentItemId.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var rawExportTarget by remember { mutableStateOf<MediaItem?>(null) }
    var compressTarget by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val exportScope = rememberCoroutineScope()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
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

            // 页面落定：更新当前项（+ 面板打开时刷新 EXIF）+ 接近尽头时向更旧方向扩展窗口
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
                val isActive = pagerState.settledPage == page && !pagerState.isScrollInProgress
                DetailPageContent(
                    item = item,
                    isActive = isActive,
                    viewModel = viewModel,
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
                // M6-T6：more_vert 菜单（RAW 导出 JPG / 普通项压缩）
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多", tint = Color.White)
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = ink.surface
                    ) {
                        val current = window?.firstOrNull { it.id == currentItemId }
                        if (current?.category == Categories.RAW) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Text(
                                        "导出为 JPG…",
                                        style = TypeTokens.body.copy(color = ink.textPrimary)
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    rawExportTarget = current
                                }
                            )
                            // M7-T3：RAW 净化禁用并提示（方案书 §16.9 范围排除）
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Text(
                                        "元数据净化…（暂不支持）",
                                        style = TypeTokens.body.copy(color = ink.textSecondary)
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    exportScope.launch {
                                        snackbar.showSnackbar("RAW 文件不参与净化（重编码会毁数据）")
                                    }
                                }
                            )
                        } else if (current != null) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Text("压缩…", style = TypeTokens.body.copy(color = ink.textPrimary))
                                },
                                onClick = {
                                    menuOpen = false
                                    compressTarget = listOf(current)
                                }
                            )
                            // M7-T3：元数据净化（HEIC 等不支持格式 → 禁用并提示）
                            val sanitizeSupported =
                                viewModel.sanitizeDispatch(current) !=
                                    com.chenxiao.myphoto.media.metadata.SanitizePipeline.Dispatch.UNSUPPORTED
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Text(
                                        if (sanitizeSupported) "元数据净化…"
                                        else "元数据净化…（暂不支持）",
                                        style = TypeTokens.body.copy(
                                            color = if (sanitizeSupported) ink.textPrimary else ink.textSecondary
                                        )
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    if (sanitizeSupported) {
                                        viewModel.openSanitize(current)
                                    } else {
                                        exportScope.launch {
                                            snackbar.showSnackbar("该格式暂不支持净化（一期仅 JPEG/PNG/WebP）")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (infoVisible) {
        val current = window?.firstOrNull { it.id == currentItemId }
        if (current != null) {
            ExifSheet(item = current, state = exifState, onDismiss = viewModel::dismissInfoSheet)
        }
    }

    // ---- M6-T6 RAW 导出确认弹窗：明示内嵌预览分辨率（非全分辨率）----
    rawExportTarget?.let { item ->
        com.chenxiao.myphoto.ui.components.CompressConfirmDialog(
            templates = emptyList(),
            defaultMode = com.chenxiao.myphoto.data.settings.CompressOutputMode.SAVE_AS,
            rawExport = true,
            rawPreviewSize = viewModel.rawPreviewSize(item),
            onConfirm = { mode, _, _ ->
                val dir = File(item.path).parentFile ?: File("/sdcard/DCIM")
                val out = File(dir, "${File(item.path).nameWithoutExtension}_export.jpg")
                exportScope.launch {
                    val r = viewModel.exportRawJpg(item, out)
                    rawExportTarget = null
                    snackbar.showSnackbar(
                        if (r.success) "已导出 ${r.width}×${r.height} JPG 到 ${out.name}"
                        else "导出失败：${r.error}"
                    )
                }
            },
            onDismiss = { rawExportTarget = null }
        )
    }
    // ---- M6 普通项压缩：复用批量启动器 ----
    if (compressTarget.isNotEmpty()) {
        com.chenxiao.myphoto.ui.components.CompressLaunchDialog(
            items = compressTarget,
            onDismiss = { compressTarget = emptyList() }
        )
    }

    // ---- M7-T3 元数据净化：检测完成 → MetadataSanitizeDialog（摘要卡 + 开关 + 三态）----
    val sanitizeTarget by viewModel.sanitizeTarget.collectAsState()
    val sanitizeDetect by viewModel.sanitizeDetect.collectAsState()
    val sanitizeResult by viewModel.sanitizeResult.collectAsState()
    val keepGpsDefault by viewModel.sanitizeKeepGps.collectAsState(initial = false)
    val keepThumbDefault by viewModel.sanitizeKeepThumbnail.collectAsState(initial = false)
    val defaultOutputMode by viewModel.sanitizeOutputMode.collectAsState(initial = null)

    if (sanitizeTarget != null && sanitizeDetect != null) {
        val target = sanitizeTarget!!
        val detect = sanitizeDetect!!
        com.chenxiao.myphoto.ui.components.MetadataSanitizeDialog(
            fileName = target.fileName,
            inventory = detect.inventory
                ?: com.chenxiao.myphoto.media.metadata.SegmentInventory.Inventory(
                    com.chenxiao.myphoto.media.metadata.SegmentInventory.Format.UNKNOWN,
                    emptyList(), false, false, false, false, false, 0L
                ),
            willRemove = detect.willRemove,
            defaultKeepGps = keepGpsDefault,
            defaultKeepThumbnail = keepThumbDefault,
            defaultMode = defaultOutputMode
                ?: com.chenxiao.myphoto.data.settings.CompressOutputMode.ASK,
            supported = detect.dispatch !=
                com.chenxiao.myphoto.media.metadata.SanitizePipeline.Dispatch.UNSUPPORTED,
            onConfirm = { keepGps, keepThumbnail, mode, remember ->
                viewModel.confirmSanitize(keepGps, keepThumbnail, mode, remember)
            },
            onDismiss = viewModel::dismissSanitize
        )
    }

    // 净化结果反馈（Snackbar）
    LaunchedEffect(sanitizeResult) {
        sanitizeResult?.let { r ->
            snackbar.showSnackbar(
                if (r.success) {
                    val removed = r.removedSummary.joinToString("、").ifEmpty { "无" }
                    "已移除 $removed（省 ${com.chenxiao.myphoto.ui.common.Format.bytes(r.savedBytes)}）"
                } else {
                    "净化失败：${r.error ?: "未知原因"}，原文件未改动"
                }
            )
            viewModel.clearSanitizeResult()
        }
    }

    com.chenxiao.myphoto.ui.components.MyPhotoSnackbarHost(
        hostState = snackbar,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DetailPageContent(
    item: MediaItem,
    isActive: Boolean,
    viewModel: DetailViewModel,
    onZoomStateChanged: (Boolean) -> Unit
) {
    val ink = myPhoto()
    var livePlaying by remember(item.id) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            item.category == Categories.VIDEO -> VideoPage(item = item, isActive = isActive)

            livePlaying && item.isLive -> LivePlaybackCard(
                item = item,
                isActive = isActive,
                viewModel = viewModel,
                onFinished = { livePlaying = false },
                modifier = Modifier.fillMaxSize()
            )

            else -> {
                // RAW 预览提取失败 → 占位图标（UI 规格 §6）
                val rawPlaceholder = if (item.category == Categories.RAW) {
                    rememberVectorPainter(Icons.Outlined.Image)
                } else null
                ZoomableImage(
                    model = mediaCoilModel(item),
                    contentDescription = item.fileName,
                    placeholderMemoryCacheKey = thumbnailCacheKey(item),
                    error = rawPlaceholder,
                    onZoomStateChanged = onZoomStateChanged
                )
            }
        }

        // LIVE 徽标常显
        if (item.isLive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
                    .background(ink.badgeBg, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("LIVE", style = TypeTokens.badge.copy(color = Color.White))
            }
            // 播放/退出按钮：未播放 play_circle，播放中 close（UI 规格 P5 §3）
            IconButton(
                onClick = { livePlaying = !livePlaying },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
            ) {
                Icon(
                    imageVector = if (livePlaying) Icons.Outlined.Close else Icons.Outlined.PlayCircle,
                    contentDescription = if (livePlaying) "退出播放" else "播放动态照片",
                    tint = Color(0xB3FFFFFF),
                    modifier = Modifier.size(40.dp)
                )
            }
        }
    }
}

/** 视频（M3-T4）：ExoPlayer 直接播放，当前页自动播放；翻走/退后台暂停，回来继续 */
@UnstableApi
@Composable
private fun VideoPage(item: MediaItem, isActive: Boolean) {
    val player = rememberExoPlayer()
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }
    LaunchedEffect(item.id) {
        prepareFilePlayer(player, File(item.path), autoPlay = false)
    }
    LaunchedEffect(isActive) {
        player.playWhenReady = isActive
    }
    PauseWhenInactive(player, isActive)
    ExoPlayerSurface(player, modifier = Modifier.fillMaxSize(), useController = true)
}

/**
 * live 播放卡片（M3-T3）：提取 MP4 → ExoPlayer 自动播放（无控制器）；
 * 播完 / 出错 / 翻走 → [onFinished] 回到静帧。
 */
@UnstableApi
@Composable
private fun LivePlaybackCard(
    item: MediaItem,
    isActive: Boolean,
    viewModel: DetailViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val player = rememberExoPlayer()
    var ready by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    LaunchedEffect(item.id) {
        val file = viewModel.prepareLiveVideo(item)
        if (file == null) {
            onFinished()
            return@LaunchedEffect
        }
        prepareFilePlayer(player, file, autoPlay = true)
        ready = true
    }

    // 翻走 / 滑动中 → 退出播放回静帧
    LaunchedEffect(isActive) {
        if (!isActive) onFinished()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onFinished()
            }

            override fun onPlayerError(error: PlaybackException) {
                onFinished()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    if (ready) {
        Box(
            modifier = modifier
                .padding(horizontal = 16.dp, vertical = 64.dp)
                .clip(ShapeTokens.card)
                .background(Color.Black)
        ) {
            ExoPlayerSurface(player, modifier = Modifier.fillMaxSize(), useController = false)
        }
    }
}
