package com.chenxiao.myphoto.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.theme.MyPhotoColors
import com.chenxiao.myphoto.ui.theme.myPhoto
import kotlin.math.atan2
import kotlin.math.hypot

/** 图表柱/扇区数据（纯展示值，计数/字节由调用方按维度换算好） */
data class ChartValue(val label: String, val display: String, val value: Float, val isUnknown: Boolean = false)

/** 两图的几何命中逻辑抽成纯函数，便于单测（Canvas 点击检测不能靠肉眼验收） */
object StatsChartGeometry {
    val horizontalPadding = 12.dp

    /** 柱命中：x 落在第 index 个等宽槽内即命中（含 0 值柱） */
    fun barIndexAt(x: Float, count: Int, left: Float, right: Float): Int? {
        if (count <= 0 || right <= left || x < left || x >= right) return null
        val slot = (right - left) / count
        return ((x - left) / slot).toInt().coerceIn(0, count - 1)
    }

    /**
     * 环段命中：极角以 12 点方向为 0°、顺时针增大，与 drawArc(startAngle=-90) 一致；
     * 半径须落在环带 [inner, outer] 内，点中心空白不触发下钻。
     */
    fun donutIndexAt(
        x: Float, y: Float, centerX: Float, centerY: Float,
        innerRadius: Float, outerRadius: Float, sweeps: List<Float>
    ): Int? {
        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        if (radius < innerRadius || radius > outerRadius || sweeps.isEmpty()) return null
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
        if (angle >= 360f) angle -= 360f
        if (angle < 0f) angle += 360f
        var acc = 0f
        sweeps.forEachIndexed { index, sweep ->
            if (angle >= acc && angle < acc + sweep) return index
            acc += sweep
        }
        // 浮点误差导致恰好落在末段边界时归最后一段
        return if (angle in (acc - 0.01f)..acc) sweeps.lastIndex else null
    }

    /** 环段配色：全部由 accent 令牌派生（深浅主题自动适配），不硬编码固定色值 */
    fun sliceColor(index: Int, ink: MyPhotoColors): Color = when (index % 6) {
        0 -> ink.accent
        1 -> ink.accent.copy(alpha = 0.82f)
        2 -> ink.accent.copy(alpha = 0.64f)
        3 -> ink.accent.copy(alpha = 0.48f)
        4 -> ink.accent.copy(alpha = 0.32f)
        else -> ink.textSecondary.copy(alpha = 0.7f)
    }
}

/**
 * 焦段柱状图（UI 规格 P6）：7 柱、柱顶数值、柱下标签；最高柱 accent、其余 accentWeak、
 * 未知柱斜纹填充；点击柱下钻。Canvas 自绘，无第三方图表库。
 */
@Composable
fun FocalBarChart(
    values: List<ChartValue>,
    progress: Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val ink = myPhoto()
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.W500, color = ink.textSecondary)
    val numberStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.W600, color = ink.textSecondary)
    val maxIndex = values.indices.maxByOrNull { values[it].value } ?: -1

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(188.dp)
            .pointerInput(values.size) {
                detectTapGestures { p ->
                    val pad = StatsChartGeometry.horizontalPadding.toPx()
                    StatsChartGeometry.barIndexAt(p.x, values.size, pad, size.width - pad)?.let(onSelect)
                }
            }
    ) {
        if (values.isEmpty()) return@Canvas
        val pad = StatsChartGeometry.horizontalPadding.toPx()
        val baseline = size.height - 28.dp.toPx()
        val top = 24.dp.toPx()
        val usableHeight = (baseline - top).coerceAtLeast(1f)
        val slot = (size.width - 2 * pad) / values.size
        val barWidth = minOf(32.dp.toPx(), slot * 0.62f)
        val max = values.maxOf { it.value }.coerceAtLeast(1f)

        values.forEachIndexed { index, value ->
            val height = (value.value / max * usableHeight * progress).coerceAtLeast(2f)
            val centerX = pad + slot * (index + 0.5f)
            val rect = Rect(centerX - barWidth / 2, baseline - height, centerX + barWidth / 2, baseline)

            if (value.isUnknown) {
                // 「未知」= 数据缺失，斜纹填充（不是低饱和强调色，避免被误读为真实分组）
                clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                    var x = rect.left - height
                    val step = 7.dp.toPx()
                    while (x < rect.right + height) {
                        drawLine(
                            color = ink.textSecondary.copy(alpha = 0.75f),
                            start = Offset(x, rect.bottom),
                            end = Offset(x + height, rect.top),
                            strokeWidth = 1.dp.toPx()
                        )
                        x += step
                    }
                }
                drawRoundRect(
                    topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(4.dp.toPx()),
                    color = ink.textSecondary.copy(alpha = 0.7f), style = Stroke(width = 1.dp.toPx())
                )
            } else {
                drawRoundRect(
                    topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(4.dp.toPx()),
                    color = if (index == maxIndex) ink.accent else ink.accentWeak
                )
            }

            drawCenteredText(
                measurer, value.display,
                numberStyle.copy(color = if (index == maxIndex) ink.accent else ink.textSecondary),
                centerX, rect.top - 4.dp.toPx(), alignBottom = true
            )
            drawCenteredText(measurer, value.label, labelStyle, centerX, baseline + 6.dp.toPx())
        }
    }
}

/**
 * 机型占比环形图（UI 规格 P6）：Top5 + 其他；中心总张数；点击环段下钻。
 * 命中角与绘制角一致（12 点起顺时针），中心空白区不响应。
 */
@Composable
fun CameraDonutChart(
    values: List<Float>,
    centerCount: Long,
    progress: Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val ink = myPhoto()
    val measurer = rememberTextMeasurer()
    val centerStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.W700, color = ink.textPrimary)
    val hintStyle = TextStyle(fontSize = 9.sp, color = ink.textSecondary)

    Canvas(
        modifier = modifier
            .size(140.dp)
            .pointerInput(values.size) {
                detectTapGestures { p ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outer = minOf(cx, cy) - 8.dp.toPx()
                    val stroke = 16.dp.toPx()
                    val inner = outer - stroke
                    val sweeps = sweepsFor(values)
                    StatsChartGeometry.donutIndexAt(p.x, p.y, cx, cy, inner, outer, sweeps)?.let(onSelect)
                }
            }
    ) {
        if (values.isEmpty()) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = minOf(cx, cy) - 8.dp.toPx()
        val stroke = 16.dp.toPx()
        val sweeps = sweepsFor(values)
        var start = -90f
        sweeps.forEachIndexed { index, full ->
            val sweep = full * progress
            if (sweep > 1f) {
                drawArc(
                    color = StatsChartGeometry.sliceColor(index, ink),
                    startAngle = start + 0.8f,
                    sweepAngle = sweep - 1.6f,
                    useCenter = false,
                    topLeft = Offset(cx - outer, cy - outer),
                    size = Size(outer * 2, outer * 2),
                    style = Stroke(width = stroke)
                )
            }
            start += sweep
        }

        drawCenteredText(
            measurer, Format.count(centerCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
            centerStyle, cx, cy - 17.dp.toPx()
        )
        drawCenteredText(measurer, "张照片", hintStyle, cx, cy + 5.dp.toPx())
    }
}

private fun sweepsFor(values: List<Float>): List<Float> {
    val total = values.fold(0f) { acc, v -> acc + v }.coerceAtLeast(1f)
    return values.map { it / total * 360f }
}

private fun DrawScope.drawCenteredText(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    centerX: Float,
    top: Float,
    alignBottom: Boolean = false
) {
    val layout = measurer.measure(text, style)
    val y = if (alignBottom) top - layout.size.height else top
    drawText(layout, topLeft = Offset(centerX - layout.size.width / 2f, y))
}
