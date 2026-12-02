package com.chenxiao.myphoto.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.settings.CompressOutputMode

/**
 * 压缩启动器（M6-T4/T5，对齐 UI 规格 §5）：
 * - 设置默认方式 = 每次询问 → 弹 CompressConfirmDialog（覆盖/另存 + 记住勾选 + 模板 chips）；
 * - 设置默认方式 = 覆盖/另存 → **不弹窗**，直接按默认方式入队执行；
 * - 勾「记住此方式」→ 落盘方式写为默认，后续不再弹窗。
 * 宿主只需提供选中 MediaItem；模板/设置/队列由共享 VM 提供，P1/P3/P5 共用。
 */
@Composable
fun CompressLaunchDialog(
    items: List<MediaItem>,
    onDismiss: () -> Unit,
    vm: CompressLaunchViewModel = hiltViewModel()
) {
    val configured by vm.settings.compressOutputMode.collectAsState(initial = null)
    val templates by vm.templates.collectAsState()
    var launched by remember { mutableStateOf(false) }

    val mode = configured ?: return // 等设置首次发射，避免误弹
    val defaultTemplate = vm.defaultTemplate()

    // 默认非「每次询问」且模板可用：不弹窗，直接按默认方式执行
    LaunchedEffect(mode, templates, launched) {
        if (launched) return@LaunchedEffect
        if (mode != CompressOutputMode.ASK && templates.isNotEmpty()) {
            launched = true
            vm.launch(
                items = items,
                mode = mode,
                remember = false,
                templateId = defaultTemplate?.id,
                templateName = defaultTemplate?.name ?: "默认模板"
            )
            onDismiss()
        }
    }

    // 求解模式为「每次询问」，或没有可用模板（需让用户看到「暂无模板」提示）时弹窗
    if (mode == CompressOutputMode.ASK || templates.isEmpty()) {
        CompressConfirmDialog(
            templates = templates,
            defaultMode = mode,
            defaultTemplateId = defaultTemplate?.id,
            onConfirm = { chosen, remember, templateId ->
                vm.launch(
                    items = items,
                    mode = chosen,
                    remember = remember,
                    templateId = templateId,
                    templateName = templates.firstOrNull { it.id == templateId }?.name ?: "默认模板"
                )
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
}

/** 供宿主判断是否有可用模板（空模板时压缩按钮置灰） */
@Composable
fun rememberHasCompressTemplates(): Boolean {
    val vm: CompressLaunchViewModel = hiltViewModel()
    val templates by vm.templates.collectAsState()
    return templates.isNotEmpty()
}
