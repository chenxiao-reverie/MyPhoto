package com.chenxiao.myphoto.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.filter.FilterSpec
import com.chenxiao.myphoto.data.repository.StatsRepository
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.components.EmptyState
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.util.Locale

/**
 * P6 统计中心（UI 规格 §4.P6，M5-T2/T3）：
 * 顶栏 → 页内 Tab（空间占用 / 拍摄分析）→ 总览/类别/文件夹 Top10 与双维度自绘图表；
 * 行、柱、环段点击一律复用 P3 结果页（FilterSpec 预置条件），Canvas 自绘零第三方图表库。
 */
@Composable
fun StatsScreen(
    onDrillDown: (spec: FilterSpec, title: String) -> Unit,
    viewModel: StatsViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val snapshot by viewModel.snapshot.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    // 图表首次进入 400ms 生长动画（一次，不循环）；hoist 在页面层，切 Tab 不重播
    val growth = remember { Animatable(0f) }
    LaunchedEffect(Unit) { growth.animateTo(1f, tween(400, easing = FastOutSlowInEasing)) }
    val progress by growth.asState()

    Column(modifier = Modifier.fillMaxSize().background(ink.bg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = SpacingTokens.pageMargin, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("统计中心", style = TypeTokens.pageTitle.copy(color = ink.textPrimary))
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SpacingTokens.pageMargin)
        ) {
            listOf("空间占用", "拍摄分析").forEachIndexed { index, label ->
                SegmentedButton(
                    selected = tab == index,
                    onClick = { tab = index },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    label = { Text(label, style = TypeTokens.body, maxLines = 1) }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin, vertical = SpacingTokens.blockGap)
        ) {
            if (tab == 0) {
                StorageTab(snapshot, onDrillDown)
            } else {
                ShootingTab(snapshot, progress, onDrillDown)
            }
            Spacer(Modifier.height(SpacingTokens.blockGap))
        }
    }
}

// ---- Tab1 空间占用 ----

@Composable
private fun StorageTab(
    snapshot: StatsRepository.Snapshot,
    onDrillDown: (FilterSpec, String) -> Unit
) {
    val ink = myPhoto()
    if (snapshot.totalCount == 0L) {
        EmptyState(
            icon = Icons.Outlined.DonutLarge,
            title = "还没有建立索引",
            subtitle = "在相册页下拉刷新或等待首次扫描完成"
        )
        return
    }

    Surface(color = ink.surface, shape = ShapeTokens.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("文件总数", style = TypeTokens.meta.copy(color = ink.textSecondary))
            Text(
                countLabel(snapshot.totalCount),
                style = TypeTokens.section.copy(color = ink.textPrimary, fontSize = 24.sp)
            )
            Spacer(Modifier.height(12.dp))
            Text("总占用", style = TypeTokens.meta.copy(color = ink.textSecondary))
            Text(
                Format.bytes(snapshot.totalBytes),
                style = TypeTokens.section.copy(color = ink.textPrimary, fontSize = 24.sp)
            )
        }
    }

    Spacer(Modifier.height(SpacingTokens.blockGap))
    SectionTitle("类别")
    snapshot.categories.forEach { entry ->
        StatRow(
            label = entry.label,
            count = entry.count,
            bytes = entry.bytes,
            ratio = ratio(entry.bytes, snapshot.totalBytes)
        ) {
            onDrillDown(
                FilterSpec(categories = listOf(entry.key)),
                "${entry.label} · ${countLabel(entry.count)} 项"
            )
        }
    }

    Spacer(Modifier.height(SpacingTokens.blockGap))
    SectionTitle("文件夹 Top 10")
    snapshot.folders.forEach { entry ->
        StatRow(
            label = entry.label,
            count = entry.count,
            bytes = entry.bytes,
            ratio = ratio(entry.bytes, snapshot.totalBytes),
            icon = Icons.Outlined.Folder
        ) {
            onDrillDown(
                FilterSpec(parentDirs = listOf(entry.key)),
                "${entry.label} · ${countLabel(entry.count)} 项"
            )
        }
    }
}

@Composable
private fun StatRow(
    label: String,
    count: Long,
    bytes: Long,
    ratio: Float,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = SpacingTokens.rowGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = TypeTokens.body.copy(color = ink.textPrimary), maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text(Format.bytes(bytes), style = TypeTokens.num.copy(color = ink.textPrimary))
            }
            Spacer(Modifier.height(2.dp))
            Text("${countLabel(count)} 项", style = TypeTokens.meta.copy(color = ink.textSecondary))
            Spacer(Modifier.height(6.dp))
            RatioBar(ratio)
        }
    }
}

@Composable
private fun RatioBar(ratio: Float) {
    val ink = myPhoto()
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(ShapeTokens.chip)
            .background(ink.chipBg)
    ) {
        if (ratio > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(ratio.coerceAtMost(1f))
                    .height(4.dp)
                    .background(ink.accent)
            )
        }
    }
}

// ---- Tab2 拍摄分析 ----

@Composable
private fun ShootingTab(
    snapshot: StatsRepository.Snapshot,
    progress: Float,
    onDrillDown: (FilterSpec, String) -> Unit
) {
    val ink = myPhoto()
    var dimension by rememberSaveable { mutableIntStateOf(0) } // 0=数量 / 1=占用空间

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        listOf("数量", "占用空间").forEachIndexed { index, label ->
            SegmentedButton(
                selected = dimension == index,
                onClick = { dimension = index },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                label = { Text(label, style = TypeTokens.meta, maxLines = 1) }
            )
        }
    }
    Spacer(Modifier.height(SpacingTokens.groupGap))

    if (!snapshot.hasFocalData && !snapshot.hasCameraData) {
        Surface(color = ink.surface, shape = ShapeTokens.card) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text(
                    "未读取到拍摄参数，先完成一次扫描",
                    style = TypeTokens.body.copy(color = ink.textSecondary)
                )
            }
        }
        return
    }

    val byBytes = dimension == 1
    // 焦段柱状图
    Surface(color = ink.surface, shape = ShapeTokens.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            SectionTitle("焦段分布")
            Text(
                "等效全画幅 · 点击柱下钻",
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
            FocalBarChart(
                values = snapshot.focal.map { entry ->
                    ChartValue(
                        label = entry.label,
                        display = if (byBytes) Format.bytes(entry.bytes) else countLabel(entry.count),
                        value = (if (byBytes) entry.bytes else entry.count).toFloat(),
                        isUnknown = entry.key == com.chenxiao.myphoto.data.db.FocalBands.UNKNOWN
                    )
                },
                progress = progress,
                onSelect = { index ->
                    val entry = snapshot.focal[index]
                    onDrillDown(
                        FilterSpec(focalBands = listOf(entry.key)),
                        "${entry.label} · ${countLabel(entry.count)} 项"
                    )
                }
            )
            Text(
                "「未知」= EXIF 未写等效焦距的文件（斜纹标识）；数据源：EXIF 35mm 字段",
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
        }
    }

    Spacer(Modifier.height(SpacingTokens.blockGap))
    // 机型环形图
    Surface(color = ink.surface, shape = ShapeTokens.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            SectionTitle("机型占比")
            Text(
                "点击环段下钻",
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CameraDonutChart(
                    values = snapshot.cameraSlices.map {
                        (if (byBytes) it.bytes else it.count).toFloat()
                    },
                    centerCount = snapshot.totalCount,
                    progress = progress,
                    onSelect = { index ->
                        val slice = snapshot.cameraSlices[index]
                        onDrillDown(
                            FilterSpec(cameraRefs = slice.refs),
                            "${slice.label} · ${countLabel(slice.count)} 项"
                        )
                    }
                )
                Spacer(Modifier.width(SpacingTokens.groupGap))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    snapshot.cameraSlices.forEachIndexed { index, slice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDrillDown(
                                        FilterSpec(cameraRefs = slice.refs),
                                        "${slice.label} · ${countLabel(slice.count)} 项"
                                    )
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(StatsChartGeometry.sliceColor(index, ink))
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                slice.label,
                                style = TypeTokens.meta.copy(color = ink.textPrimary),
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (byBytes) {
                                    "${Format.bytes(slice.bytes)} · ${percent(slice.bytes, snapshot.totalBytes)}"
                                } else {
                                    "${countLabel(slice.count)} · ${percent(slice.count, snapshot.totalCount)}"
                                },
                                style = TypeTokens.meta.copy(color = ink.textSecondary),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val ink = myPhoto()
    Text(
        text,
        style = TypeTokens.section.copy(color = ink.textPrimary),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

private fun ratio(part: Long, whole: Long): Float =
    if (whole <= 0L) 0f else (part.toFloat() / whole.toFloat()).coerceIn(0f, 1f)

private fun percent(part: Long, whole: Long): String =
    if (whole <= 0L) "0%" else "%.0f%%".format(Locale.US, part * 100f / whole)

private fun countLabel(count: Long): String =
    Format.count(count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
