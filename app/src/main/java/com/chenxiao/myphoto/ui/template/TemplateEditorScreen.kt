package com.chenxiao.myphoto.ui.template

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.template.RuleDraft
import com.chenxiao.myphoto.data.template.TemplateDraftCodec
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * P4b 规则编辑器（M2-T2，UI 规格 §4.P4b）：
 * 取消 | 新建/编辑模板 | 保存（校验不过置灰）→ 名称 → 置顶开关 → 规则行列表 → + 添加规则；
 * 校验失败行内红字不弹窗；编辑内置模板顶部信息条。
 */
@Composable
fun TemplateEditorScreen(
    onBack: () -> Unit,
    viewModel: TemplateEditorViewModel = hiltViewModel()
) {
    val ink = myPhoto()
    val draft by viewModel.draft.collectAsState()
    val validation by viewModel.validation.collectAsState()
    val isBuiltin by viewModel.isBuiltin.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ink.bg)
            .imePadding()
    ) {
        // ---- 顶栏 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("取消", style = TypeTokens.body, color = ink.textSecondary)
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (viewModel.isNew) "新建模板" else "编辑模板",
                style = TypeTokens.section.copy(color = ink.textPrimary)
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                enabled = validation.isValid,
                onClick = { viewModel.save(onDone = onBack) }
            ) {
                Text(
                    "保存",
                    style = TypeTokens.section,
                    color = if (validation.isValid) ink.accent else ink.textSecondary.copy(alpha = 0.5f)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin)
                .padding(bottom = 32.dp)
        ) {
            // ---- 内置模板信息条 ----
            if (isBuiltin) {
                Surface(
                    color = ink.accentWeak,
                    shape = ShapeTokens.field,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        "这是内置模板，可编辑；误删可从模板管理右上角「恢复内置模板」重建",
                        style = TypeTokens.meta.copy(color = ink.accent),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            // ---- 名称 ----
            OutlinedTextField(
                value = draft.name,
                onValueChange = viewModel::setName,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                label = { Text("名称", style = TypeTokens.meta) },
                textStyle = TypeTokens.body.copy(color = ink.textPrimary),
                singleLine = true,
                isError = validation.nameError != null,
                supportingText = {
                    validation.nameError?.let { Text(it, style = TypeTokens.meta, color = ink.danger) }
                },
                shape = ShapeTokens.field
            )

            // ---- 置顶开关行 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("置顶", style = TypeTokens.body.copy(color = ink.textPrimary))
                    Text("在主页胶囊行显示", style = TypeTokens.meta.copy(color = ink.textSecondary))
                }
                Switch(
                    checked = draft.pinned,
                    onCheckedChange = viewModel::setPinned,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = ink.accent,
                        uncheckedTrackColor = ink.outline,
                        checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                        uncheckedThumbColor = androidx.compose.ui.graphics.Color.White
                    )
                )
            }

            // ---- 规则行列表 ----
            Text(
                "规则",
                style = TypeTokens.section.copy(color = ink.textPrimary),
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
            )
            draft.rules.forEachIndexed { index, rule ->
                RuleRow(
                    rule = rule,
                    error = validation.ruleErrors.getOrNull(index),
                    canDelete = draft.rules.size > 1,
                    onChange = { viewModel.updateRule(index, it) },
                    onDelete = { viewModel.removeRule(index) }
                )
                Spacer(Modifier.height(SpacingTokens.groupGap))
            }
            TextButton(onClick = viewModel::addRule) {
                Text("+ 添加规则", style = TypeTokens.body, color = ink.accent)
            }
        }
    }
}

// ---- 规则行：类别多选 chips + 操作符下拉 + 数值输入 + 行尾删除 ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleRow(
    rule: RuleDraft,
    error: String?,
    canDelete: Boolean,
    onChange: (RuleDraft) -> Unit,
    onDelete: () -> Unit
) {
    val ink = myPhoto()
    Surface(
        color = ink.surface,
        shape = ShapeTokens.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TemplateDraftCodec.editableCategories.forEach { cat ->
                    val selected = cat in rule.categories
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val next = if (selected) rule.categories - cat else rule.categories + cat
                            onChange(rule.copy(categories = next))
                        },
                        label = { Text(TemplateDraftCodec.categoryLabels[cat] ?: cat, style = TypeTokens.body) },
                        shape = ShapeTokens.chip,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ink.chipBg,
                            selectedContainerColor = ink.accentWeak,
                            selectedLabelColor = ink.accent
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OpDropdown(op = rule.op, onOpChange = { onChange(rule.copy(op = it)) })
                Spacer(Modifier.width(8.dp))
                MbField(
                    value = rule.minMb,
                    onValueChange = { onChange(rule.copy(minMb = it)) },
                    modifier = Modifier.weight(1f)
                )
                if (rule.op == SizeOps.BETWEEN) {
                    Spacer(Modifier.width(8.dp))
                    MbField(
                        value = rule.maxMb,
                        onValueChange = { onChange(rule.copy(maxMb = it)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onDelete, enabled = canDelete) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "删除规则",
                        tint = if (canDelete) ink.textSecondary else ink.outline
                    )
                }
            }
            if (error != null) {
                Spacer(Modifier.height(6.dp))
                Text(error, style = TypeTokens.meta, color = ink.danger)
            }
        }
    }
}

/** 操作符下拉（大于/小于/介于） */
@Composable
private fun OpDropdown(op: String, onOpChange: (String) -> Unit) {
    val ink = myPhoto()
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clickable { open = true }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(TemplateDraftCodec.opLabels[op] ?: op, style = TypeTokens.body.copy(color = ink.textPrimary))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = "操作符", tint = ink.textSecondary)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = ink.surface) {
        TemplateDraftCodec.opChoices.forEach { choice ->
            DropdownMenuItem(
                text = { Text(TemplateDraftCodec.opLabels[choice] ?: choice, style = TypeTokens.body) },
                onClick = {
                    open = false
                    onOpChange(choice)
                }
            )
        }
    }
}

/** 整数 MB 输入框（t.num，后缀 MB） */
@Composable
private fun MbField(value: Long, onValueChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    val ink = myPhoto()
    OutlinedTextField(
        value = if (value > 0) value.toString() else "",
        onValueChange = { text ->
            onValueChange(text.filter { it.isDigit() }.take(6).toLongOrNull() ?: 0L)
        },
        modifier = modifier,
        textStyle = TypeTokens.num.copy(color = ink.textPrimary),
        singleLine = true,
        placeholder = { Text("0", style = TypeTokens.num.copy(color = ink.textSecondary)) },
        suffix = { Text("MB", style = TypeTokens.meta.copy(color = ink.textSecondary)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = ShapeTokens.field
    )
}
