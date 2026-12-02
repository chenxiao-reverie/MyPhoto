package com.chenxiao.myphoto.ui.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * P5 沉浸式可缩放图片（UI 规格 §7 手势表）：
 * - 双击：2x ↔ 1x
 * - 双指：1x–5x，超界回弹（上限 8x 触发回弹至 5x）
 * - 缩放时单指拖动；未缩放时不消费事件 → HorizontalPager 左右滑
 * @param model Coil 模型：File（JPG/HEIC/GIF…）或 RawPreviewModel（RAW 内嵌预览，M3-T1）
 * @param placeholderMemoryCacheKey 缩略图缓存键（见 thumbnailCacheKey）：大图解码前先显示网格/列表里已缓存的缩略图，不闪黑
 * @param lockedPager 是否锁定 pager 滚动（scale > 1 时 true）
 */
@Composable
fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderMemoryCacheKey: String? = null,
    error: Painter? = null,
    onZoomStateChanged: (isZoomed: Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

    fun maxOffsetFor(s: Float): Pair<Float, Float> {
        val maxX = (viewSize.width * (s - 1f)) / 2f
        val maxY = (viewSize.height * (s - 1f)) / 2f
        return maxX to maxY
    }

    /** 手势结束回弹（§7：超界回弹；1x 时归零） */
    fun settle() {
        scope.launch {
            val s = scale.value
            val targetScale = when {
                s > 5f -> 5f
                s < 1f -> 1f
                else -> s
            }
            if (targetScale != s) {
                scale.animateTo(targetScale, tween(220))
            }
            val (maxX, maxY) = maxOffsetFor(scale.value)
            val tx = offsetX.value.coerceIn(-maxX, maxX)
            val ty = offsetY.value.coerceIn(-maxY, maxY)
            if (scale.value <= 1.001f) {
                if (offsetX.value != 0f || offsetY.value != 0f) {
                    launch { offsetX.animateTo(0f, tween(220)) }
                    launch { offsetY.animateTo(0f, tween(220)) }
                }
            } else {
                launch { offsetX.animateTo(tx, tween(180)) }
                launch { offsetY.animateTo(ty, tween(180)) }
            }
            onZoomStateChanged(scale.value > 1.001f)
        }
    }

    LaunchedEffect(Unit) {
        // 保证初始回调
        onZoomStateChanged(false)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .pointerInput(model) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zoomedOrPanned = false
                    do {
                        val event = awaitPointerEvent()
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val canPan = scale.value > 1.001f || zoomChange != 1f
                        if (!zoomedOrPanned) {
                            val touchSlop = viewConfiguration.touchSlop
                            val zoomed = abs(zoomChange - 1f) > 0.01f
                            val panned = panChange.getDistance() > touchSlop
                            if (zoomed || (panned && canPan)) zoomedOrPanned = true
                        }
                        if (zoomedOrPanned) {
                            if (zoomChange != 1f) {
                                scope.launch {
                                    scale.snapTo((scale.value * zoomChange).coerceIn(0.4f, 8f))
                                }
                            }
                            // 仅缩放态下允许 pan；未缩放双指 pan 不消费（留给未来双击快捷）
                            if (canPan && panChange != Offset.Zero && scale.value > 1.001f) {
                                scope.launch {
                                    offsetX.snapTo(offsetX.value + panChange.x)
                                    offsetY.snapTo(offsetY.value + panChange.y)
                                }
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (zoomedOrPanned) settle()
                }
            }
            .pointerInput(model) {
                detectTapGestures(
                    onDoubleTap = {
                        scope.launch {
                            if (scale.value > 1.5f) {
                                scale.animateTo(1f, tween(220))
                                launch { offsetX.animateTo(0f, tween(220)) }
                                launch { offsetY.animateTo(0f, tween(220)) }
                                onZoomStateChanged(false)
                            } else {
                                scale.animateTo(2f, tween(220))
                                onZoomStateChanged(true)
                            }
                        }
                    }
                )
            }
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(model)
                .apply {
                    if (placeholderMemoryCacheKey != null) placeholderMemoryCacheKey(placeholderMemoryCacheKey)
                }
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            error = error,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    translationX = offsetX.value
                    translationY = offsetY.value
                }
        )
    }
}
