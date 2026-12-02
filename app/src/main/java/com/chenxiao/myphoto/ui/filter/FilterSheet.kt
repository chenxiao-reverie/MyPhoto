package com.chenxiao.myphoto.ui.filter

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.filter.FOCAL_CHIP_LABELS
import com.chenxiao.myphoto.data.filter.FilterSpec
import com.chenxiao.myphoto.data.filter.FormatChips
import com.chenxiao.myphoto.data.filter.SizeCats
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.gallery.formatDateKey
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import java.time.Instant
import java.time.ZoneId

/**
 * P2 筛选面板（UI 规格 §4.P2，ModalBottomSheet ~78%）：
 * 模板 chips / 大小（类别分段+操作符+数值）/ 格式 chips / 日期（快捷+自定义）/ 焦段 chips /
 * 底部「查看 N 项结果」（计数防抖 300ms 在 VM）。
 * 关闭（遮罩/下滑）条件保留；「重置」清空全部条件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    spec: FilterSpec,
    templates: List<SizeTemplate>,
    count: Int,
    onSpecChange: (FilterSpec) -> Unit,
    onReset: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    // 真机回归：Sheet 默认「半展开」态只露出内容下半段，键盘顶起后「大小」栏被推出可视区；
    // M3 1.3.1 在外层 Box 统一消费 imePadding，Sheet 内再加 imePadding 补 0。
    // 改为整张展开（符合规格 ~78%），键盘弹出时 Sheet 整体上移、可视区收缩，聚焦框随滚动可见。
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ink.surface,
        shape = ShapeTokens.sheetTop
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin)
        ) {
            // ---- 标题行「筛选」+ 重置 ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("筛选", style = TypeTokens.section.copy(color = ink.textPrimary))
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReset) {
                    Text("重置", style = TypeTokens.meta.copy(color = ink.textSecondary))
                }
            }
            SectionTitle("模板")
            templates.forEach { tpl ->
                FilterChip(
                    selected = spec.templateId == tpl.id,
                    onClick = {
                        onSpecChange(
                            if (spec.templateId == tpl.id) spec.copy(templateId = null)
                            else spec.copy(templateId = tpl.id)
                        )
                    },
                    label = { Text(tpl.name, style = TypeTokens.body) },
                    shape = ShapeTokens.chip,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = ink.chipBg,
                        selectedContainerColor = ink.accentWeak,
                        selectedLabelColor = ink.accent
                    )
                )
            }
            if (templates.isEmpty()) {
                Text(
                    "暂无置顶模板，可在模板管理中置顶",
                    style = TypeTokens.meta.copy(color = ink.textSecondary)
                )
            }

            Spacer(Modifier.height(16.dp))
            SectionTitle("大小")
            // 类别分段（全部/照片/视频）
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SizeCats.ordered.forEachIndexed { index, cat ->
                    SegmentedButton(
                        selected = spec.sizeCat == cat,
                        onClick = { onSpecChange(spec.copy(sizeCat = cat)) },
                        shape = SegmentedButtonDefaults.itemShape(index, SizeCats.ordered.size),
                        label = {
                            Text(
                                SizeCats.labels[cat] ?: cat,
                                style = TypeTokens.meta,
                                maxLines = 1
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SizeOpRow(spec = spec, onSpecChange = onSpecChange)

            Spacer(Modifier.height(16.dp))
            SectionTitle("格式")
            ChipFlowRow {
                FormatChips.ordered.forEach { chip ->
                    FilterChip(
                        selected = chip in spec.formats,
                        onClick = {
                            val next =
                                if (chip in spec.formats) spec.formats - chip else spec.formats + chip
                            onSpecChange(spec.copy(formats = next))
                        },
                        label = {
                            Text(
                                if (chip == FormatChips.VIDEO) "视频" else chip,
                                style = TypeTokens.body
                            )
                        },
                        shape = ShapeTokens.chip,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ink.chipBg,
                            selectedContainerColor = ink.accentWeak,
                            selectedLabelColor = ink.accent
                        )
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionTitle("日期")
            ChipFlowRow {
                listOf("今天" to 0L, "7 天" to 7L, "30 天" to 30L).forEach { (label, days) ->
                    FilterChip(
                        selected = false, // 快捷 chip 为瞬时动作，选中态不持久
                        onClick = {
                            val start = if (days == 0L) startOfToday() else
                                System.currentTimeMillis() - days * 24 * 3600 * 1000
                            onSpecChange(spec.copy(dateStartMs = start, dateEndMs = null))
                        },
                        label = { Text(label, style = TypeTokens.body) },
                        shape = ShapeTokens.chip,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ink.chipBg
                        )
                    )
                }
                FilterChip(
                    selected = spec.dateEndMs != null,
                    onClick = {
                        onSpecChange(
                            if (spec.dateEndMs != null) spec.copy(dateEndMs = null)
                            else spec.copy(dateEndMs = endOfToday())
                        )
                    },
                    label = { Text("自定义", style = TypeTokens.body) },
                    shape = ShapeTokens.chip,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = ink.chipBg,
                        selectedContainerColor = ink.accentWeak,
                        selectedLabelColor = ink.accent
                    )
                )
            }
            if (spec.dateEndMs != null) {
                Spacer(Modifier.height(8.dp))
                DateRangeRow(
                    startMs = spec.dateStartMs,
                    endMs = spec.dateEndMs,
                    onStartChange = { onSpecChange(spec.copy(dateStartMs = it)) },
                    onEndChange = { onSpecChange(spec.copy(dateEndMs = it)) }
                )
            }

            Spacer(Modifier.height(16.dp))
            SectionTitle("焦段")
            ChipFlowRow {
                FocalBands.ordered.filter { it != FocalBands.UNKNOWN }.forEach { band ->
                    FilterChip(
                        selected = band in spec.focalBands,
                        onClick = {
                            val next =
                                if (band in spec.focalBands) spec.focalBands - band
                                else spec.focalBands + band
                            onSpecChange(spec.copy(focalBands = next))
                        },
                        label = {
                            Text(
                                FOCAL_CHIP_LABELS[band] ?: band,
                                style = TypeTokens.body
                            )
                        },
                        shape = ShapeTokens.chip,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ink.chipBg,
                            selectedContainerColor = ink.accentWeak,
                            selectedLabelColor = ink.accent
                        )
                    )
                }
                // M5-T3：P6 未知柱下钻带 UNKNOWN 条件；默认 6 档不变，但激活时显式露出可移除的 chip
                if (FocalBands.UNKNOWN in spec.focalBands) {
                    FilterChip(
                        selected = true,
                        onClick = {
                            onSpecChange(spec.copy(focalBands = spec.focalBands - FocalBands.UNKNOWN))
                        },
                        label = { Text("未知", style = TypeTokens.body) },
                        shape = ShapeTokens.chip,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ink.chipBg,
                            selectedContainerColor = ink.accentWeak,
                            selectedLabelColor = ink.accent
                        )
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onApply,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = ShapeTokens.button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ink.accent,
                    contentColor = androidx.compose.ui.graphics.Color.White
                )
            ) {
                Text("查看 ${Format.count(count)} 项结果", style = TypeTokens.section)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---- 小组件 ----

@Composable
private fun SectionTitle(text: String) {
    val ink = myPhoto()
    Text(
        text,
        style = TypeTokens.section.copy(color = ink.textPrimary),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

/** 简易流式 chips 容器（横向自动换行） */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChipFlowRow(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

@Composable
private fun MbNumberField(
    value: Long,
    onValueChange: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val ink = myPhoto()
    OutlinedTextField(
        value = if (value > 0) value.toString() else "",
        onValueChange = { text ->
            onValueChange(text.filter { it.isDigit() }.take(6).toLongOrNull() ?: 0L)
        },
        modifier = modifier.width(120.dp),
        textStyle = TypeTokens.num.copy(color = ink.textPrimary),
        singleLine = true,
        placeholder = { Text("0", style = TypeTokens.num.copy(color = ink.textSecondary)) },
        suffix = { Text("MB", style = TypeTokens.meta.copy(color = ink.textSecondary)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = ShapeTokens.field
    )
}

/**
 * 操作符下拉（大于/小于/介于）+ 数值输入（介于显示两框）。
 * sizeOp == null 表示「未启用自定义大小」；只要输入了数值就按「大于（GE）」生效——
 * 真机回归：旧版把「大于」映射为 null，输入 35MB 后条件被构建器跳过，结果不过滤。
 */
@Composable
private fun SizeOpRow(spec: FilterSpec, onSpecChange: (FilterSpec) -> Unit) {
    val ink = myPhoto()
    var opMenuOpen by remember { mutableStateOf(false) }
    val opLabel = when (spec.sizeOp) {
        SizeOps.LE -> "小于"
        SizeOps.BETWEEN -> "介于"
        else -> "大于"
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .clickable { opMenuOpen = true }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(opLabel, style = TypeTokens.body.copy(color = ink.textPrimary))
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = "操作符",
                tint = ink.textSecondary
            )
        }
        DropdownMenu(
            expanded = opMenuOpen,
            onDismissRequest = { opMenuOpen = false },
            containerColor = ink.surface
        ) {
            listOf(
                "大于" to SizeOps.GE,          // 大小「大于」按 ≥ 语义（Enums.SizeOps 注）
                "小于" to SizeOps.LE,
                "介于" to SizeOps.BETWEEN
            ).forEach { (label, op) ->
                DropdownMenuItem(
                    text = { Text(label, style = TypeTokens.body) },
                    onClick = {
                        opMenuOpen = false
                        // 未输数值时构建器仍视为未启用（需 sizeMinMb > 0），不影响其他条件
                        onSpecChange(spec.copy(sizeOp = op))
                    }
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MbNumberField(
            value = spec.sizeMinMb,
            onValueChange = {
                // 直接输入数值 = 启用自定义大小；未显式选操作符时按「大于（GE）」
                onSpecChange(spec.copy(sizeOp = spec.sizeOp ?: SizeOps.GE, sizeMinMb = it))
            }
        )
        if (spec.sizeOp == SizeOps.BETWEEN) {
            Spacer(Modifier.width(8.dp))
            MbNumberField(
                value = spec.sizeMaxMb,
                onValueChange = {
                    // max>min 校验（介于语义才生效，见 FilterQueryBuilder.build）
                    onSpecChange(spec.copy(sizeMaxMb = it))
                }
            )
        }
    }
}

/** 自定义起止日期选择行（M3 DatePickerDialog） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeRow(
    startMs: Long?,
    endMs: Long?,
    onStartChange: (Long?) -> Unit,
    onEndChange: (Long?) -> Unit
) {
    val ink = myPhoto()
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        DateField(
            label = "开始日期",
            text = startMs?.let { formatDateKey(it) },
            onClick = { pickStart = true }
        )
        Spacer(Modifier.width(12.dp))
        DateField(
            label = "结束日期",
            text = endMs?.let { formatDateKey(it) },
            onClick = { pickEnd = true }
        )
    }

    val pickStartState = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = startMs
    )
    val pickEndState = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = endMs
    )

    if (pickStart) {
        DatePickerDialog(
            onDismissRequest = { pickStart = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickStart = false
                        onStartChange(pickStartState.selectedDateMillis)
                    }
                ) { Text("确定", style = TypeTokens.section) }
            },
            dismissButton = {
                TextButton(onClick = { pickStart = false }) {
                    Text("取消", style = TypeTokens.body)
                }
            }
        ) {
            DatePicker(state = pickStartState)
        }
    }
    if (pickEnd) {
        DatePickerDialog(
            onDismissRequest = { pickEnd = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickEnd = false
                        onEndChange(
                            pickEndState.selectedDateMillis?.let {
                                it + 24 * 3600 * 1000 - 1  // 结束日含当天全天
                            }
                        )
                    }
                ) { Text("确定", style = TypeTokens.section) }
            },
            dismissButton = {
                TextButton(onClick = { pickEnd = false }) {
                    Text("取消", style = TypeTokens.body)
                }
            }
        ) {
            DatePicker(state = pickEndState)
        }
    }
}

@Composable
private fun DateField(label: String, text: String?, onClick: () -> Unit) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = TypeTokens.meta.copy(color = ink.textSecondary))
        Spacer(Modifier.width(8.dp))
        Text(
            text ?: "选择",
            style = TypeTokens.num.copy(color = if (text != null) ink.textPrimary else ink.textSecondary)
        )
    }
}

private fun startOfToday(): Long =
    Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay()
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun endOfToday(): Long = startOfToday() + 24 * 3600 * 1000 - 1
