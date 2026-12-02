package com.chenxiao.myphoto.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * CompressConfirmDialog（UI 规格 §5，M6-T2 D14）：
 * **只列两种落盘方式（覆盖原图 / 另存副本）** +「记住此方式，不再提醒」+ 模板 chips（pinned 优先）。
 * 「每次询问」是设置页的默认值策略，不是输出方式——默认非「每次询问」时本弹窗不出现。
 * 覆盖模式提示「原图将移入回收站，可恢复」。取消/确认文字钮，项目令牌风格。
 */
@Composable
fun CompressConfirmDialog(
    templates: List<CompressTemplate>,
    defaultMode: CompressOutputMode,
    defaultTemplateId: Long? = null,
    rawExport: Boolean = false,
    rawPreviewSize: String? = null,
    onConfirm: (mode: CompressOutputMode, remember: Boolean, templateId: Long?) -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    // 弹窗里的输出方式只有两种；「每次询问」不是落盘方式
    val destinations = listOf(CompressOutputMode.OVERWRITE, CompressOutputMode.SAVE_AS)
    var mode by remember(defaultMode) {
        mutableStateOf(
            if (defaultMode in destinations) defaultMode else CompressOutputMode.SAVE_AS
        )
    }
    var remember by remember { mutableStateOf(false) }
    var templateId by remember(defaultTemplateId) { mutableStateOf(defaultTemplateId) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ink.surface,
            shape = ShapeTokens.card,
            border = BorderStroke(1.dp, ink.outline)
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text("压缩设置", style = TypeTokens.section.copy(color = ink.textPrimary))
                Spacer(Modifier.height(6.dp))
                Text(
                    if (rawExport) "RAW 导出为 JPG" else "选择输出方式与压缩模板",
                    style = TypeTokens.meta.copy(color = ink.textSecondary)
                )
                if (rawExport && rawPreviewSize != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "使用内嵌最大预览 $rawPreviewSize，非 RAW 全分辨率",
                        style = TypeTokens.meta.copy(color = ink.danger)
                    )
                }

                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(14.dp))
                    Text("输出方式", style = TypeTokens.section.copy(color = ink.textPrimary))
                    destinations.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { mode = option }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == option,
                                onClick = { mode = option },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = ink.accent,
                                    unselectedColor = ink.textSecondary
                                )
                            )
                            Text(
                                option.label,
                                style = TypeTokens.body.copy(color = ink.textPrimary)
                            )
                        }
                    }
                    if (mode == CompressOutputMode.OVERWRITE) {
                        Text(
                            "原图将移入回收站（可恢复），压缩产物占用原路径",
                            style = TypeTokens.meta.copy(color = ink.danger)
                        )
                    } else {
                        Text(
                            "原图保留，另存一份压缩产物",
                            style = TypeTokens.meta.copy(color = ink.textSecondary)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { remember = !remember },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = remember,
                            onCheckedChange = { remember = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = ink.accent,
                                uncheckedColor = ink.textSecondary
                            )
                        )
                        Text(
                            "记住此方式，不再提醒",
                            style = TypeTokens.body.copy(color = ink.textPrimary)
                        )
                    }
                    if (remember) {
                        Text(
                            "下次按「${mode.label}」直接执行，不再弹窗；可在设置中改回「每次询问」",
                            style = TypeTokens.meta.copy(color = ink.textSecondary)
                        )
                    }

                    if (!rawExport) {
                        Spacer(Modifier.height(10.dp))
                        Text("压缩模板", style = TypeTokens.section.copy(color = ink.textPrimary))
                        Spacer(Modifier.height(6.dp))
                        // pinned 优先，其次按 sortIndex
                        val ordered = templates.sortedWith(
                            compareByDescending<CompressTemplate> { it.pinned }.thenBy { it.sortIndex }
                        )
                        ordered.forEach { tpl ->
                            FilterChip(
                                selected = templateId == tpl.id,
                                onClick = {
                                    templateId = if (templateId == tpl.id) null else tpl.id
                                },
                                label = { Text(tpl.name, style = TypeTokens.body) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ink.chipBg,
                                    selectedContainerColor = ink.accentWeak,
                                    selectedLabelColor = ink.accent
                                )
                            )
                        }
                        if (ordered.isEmpty()) {
                            Text(
                                "暂无压缩模板，可在模板管理中新建",
                                style = TypeTokens.meta.copy(color = ink.textSecondary)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ink.outline, thickness = 1.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = TypeTokens.body.copy(color = ink.textSecondary))
                    }
                    TextButton(
                        onClick = { onConfirm(mode, remember, templateId) },
                        enabled = rawExport || templateId != null
                    ) {
                        Text(
                            "确定",
                            style = TypeTokens.section.copy(
                                color = if (rawExport || templateId != null) ink.accent else ink.textSecondary
                            )
                        )
                    }
                }
            }
        }
    }
}
