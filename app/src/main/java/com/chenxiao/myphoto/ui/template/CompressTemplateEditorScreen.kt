package com.chenxiao.myphoto.ui.template

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.FitModes
import com.chenxiao.myphoto.data.db.PhotoFormats
import com.chenxiao.myphoto.data.db.Platforms
import com.chenxiao.myphoto.data.template.CompressTemplateValidation
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto
import kotlinx.coroutines.launch

/**
 * P4c 压缩模板编辑器（M6-T3，UI 规格 §4.P4c）：
 * 顶栏 取消/保存（校验不过置灰）→ 名称 + 平台 + 置顶 → 照片参数（格式/质量/尺寸/适配/目标体积）
 * → 视频参数（分辨率/码率/音频）→ 校验行内红字不弹窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompressTemplateEditorScreen(
    onBack: () -> Unit,
    viewModel: CompressTemplateEditorViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val draft by viewModel.draft.collectAsState()
    val errors by viewModel.validation.collectAsState()
    val isBuiltin by viewModel.isBuiltin.collectAsState()
    val scope = rememberCoroutineScope()
    val valid = CompressTemplateValidation.isValid(draft)

    Column(Modifier.fillMaxSize().background(ink.bg).imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "取消", tint = ink.textPrimary)
            }
            Text(
                if (viewModel.isNew) "新建压缩模板" else "编辑压缩模板",
                style = TypeTokens.section.copy(color = ink.textPrimary),
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { scope.launch { viewModel.save(); onBack() } },
                enabled = valid
            ) {
                Text(
                    "保存",
                    style = TypeTokens.section.copy(color = if (valid) ink.accent else ink.textSecondary)
                )
            }
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = SpacingTokens.pageMargin)) {
            if (isBuiltin) {
                Text(
                    "这是内置模板，可编辑；误删可从设置恢复默认",
                    style = TypeTokens.meta.copy(color = ink.textSecondary),
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            OutlinedTextField(
                value = draft.name,
                onValueChange = { text -> viewModel.update { it.copy(name = text) } },
                label = { Text("模板名称", style = TypeTokens.meta) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.field
            )

            SectionTitle("平台")
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Platforms.labels.keys.forEach { p ->
                    FilterChip(
                        selected = draft.platform == p,
                        onClick = { viewModel.update { it.copy(platform = p) } },
                        label = { Text(Platforms.labels[p] ?: p, style = TypeTokens.body) },
                        colors = chipColors(ink.accent, ink.accentWeak, ink.chipBg)
                    )
                }
            }

            SwitchRow("置顶（主页胶囊与压缩弹窗快捷显示）", draft.pinned) { on ->
                viewModel.update { it.copy(pinned = on) }
            }

            SectionTitle("照片参数")
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf(PhotoFormats.JPEG, PhotoFormats.WEBP).forEach { f ->
                    FilterChip(
                        selected = draft.photoFormat == f,
                        onClick = { viewModel.update { it.copy(photoFormat = f) } },
                        label = { Text(f, style = TypeTokens.body) },
                        colors = chipColors(ink.accent, ink.accentWeak, ink.chipBg)
                    )
                }
            }
            Text("质量 ${draft.jpegQuality}", style = TypeTokens.body.copy(color = ink.textPrimary))
            Slider(
                value = draft.jpegQuality.toFloat(),
                onValueChange = { q -> viewModel.update { it.copy(jpegQuality = q.toInt()) } },
                valueRange = 40f..95f,
                colors = SliderDefaults.colors(activeTrackColor = ink.accent, thumbColor = ink.accent)
            )

            NumberField("目标宽（0=不限）", draft.targetWidth) { v ->
                viewModel.update { it.copy(targetWidth = v) }
            }
            NumberField("目标高（0=不限）", draft.targetHeight) { v ->
                viewModel.update { it.copy(targetHeight = v) }
            }
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf(FitModes.SCALE, FitModes.CROP).forEach { mode ->
                    FilterChip(
                        selected = draft.fitMode == mode,
                        onClick = { viewModel.update { it.copy(fitMode = mode) } },
                        label = {
                            Text(
                                if (mode == FitModes.SCALE) "SCALE 保比例" else "CROP 中心裁剪",
                                style = TypeTokens.body
                            )
                        },
                        colors = chipColors(ink.accent, ink.accentWeak, ink.chipBg)
                    )
                }
            }
            Text(
                if (draft.fitMode == FitModes.SCALE) "SCALE 不改变构图" else "CROP 中心裁剪到目标比例",
                style = TypeTokens.meta.copy(color = ink.textSecondary)
            )
            NumberField("目标体积 KB（0=不迭代）", draft.targetSizeKb) { v ->
                viewModel.update { it.copy(targetSizeKb = v) }
            }

            SectionTitle("视频参数（0×0=不转码视频）")
            NumberField("视频宽", draft.videoWidth) { v -> viewModel.update { it.copy(videoWidth = v) } }
            NumberField("视频高", draft.videoHeight) { v -> viewModel.update { it.copy(videoHeight = v) } }
            NumberField("码率 Mbps", draft.videoBitrateMbps) { v ->
                viewModel.update { it.copy(videoBitrateMbps = v) }
            }
            SwitchRow("保留音频", draft.videoKeepAudio) { on ->
                viewModel.update { it.copy(videoKeepAudio = on) }
            }

            Text(
                "输出方式（覆盖/另存）在执行时询问，可在设置中设为默认",
                style = TypeTokens.meta.copy(color = ink.textSecondary),
                modifier = Modifier.padding(vertical = 12.dp)
            )

            errors.forEach { err ->
                Text(err, style = TypeTokens.meta.copy(color = ink.danger))
            }
        }
    }
}

@Composable
private fun chipColors(accent: androidx.compose.ui.graphics.Color, weak: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color) =
    FilterChipDefaults.filterChipColors(
        containerColor = bg, selectedContainerColor = weak, selectedLabelColor = accent
    )

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = TypeTokens.section.copy(color = myPhoto().textPrimary),
        modifier = Modifier.padding(vertical = 10.dp)
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val ink = myPhoto()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = TypeTokens.body.copy(color = ink.textPrimary), modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = ink.accent, checkedTrackColor = ink.accentWeak)
        )
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    val ink = myPhoto()
    OutlinedTextField(
        value = if (value > 0) value.toString() else "",
        onValueChange = { text -> onChange(text.filter { it.isDigit() }.take(6).toIntOrNull() ?: 0) },
        label = { Text(label, style = TypeTokens.meta) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = TypeTokens.num.copy(color = ink.textPrimary),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = ShapeTokens.field
    )
}
