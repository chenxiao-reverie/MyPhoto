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
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.media.metadata.SegmentInventory
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/**
 * MetadataSanitizeDialog（UI 规格 v1.3，M7-T3）：
 * - **检测摘要卡**：发现哪些元数据段（XMP / IPTC / C2PA / GPS / 缩略图 / MakerNotes / Software / 注释…），
 *   读取用 SegmentInventory（自研，替代 metadata-extractor）；
 * - **GPS / 缩略图开关**（默认关 = 去除，方案书 §16.9）；
 * - **输出三态复用 §16.8**：覆盖原图（原图进回收站可逆）/ 另存副本 +「记住此方式」勾选；
 * - 合规文案：只承诺「移除清单内的元数据段」，不承诺「抹掉 AI 痕迹/完全匿名」。
 */
@Composable
fun MetadataSanitizeDialog(
    fileName: String,
    inventory: SegmentInventory.Inventory,
    /** 已移除项预览（检测阶段推断，如 XMP/IPTC/MakerNotes） */
    willRemove: List<String>,
    defaultKeepGps: Boolean,
    defaultKeepThumbnail: Boolean,
    defaultMode: CompressOutputMode,
    supported: Boolean,
    onConfirm: (keepGps: Boolean, keepThumbnail: Boolean, mode: CompressOutputMode, remember: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    val destinations = listOf(CompressOutputMode.OVERWRITE, CompressOutputMode.SAVE_AS)
    var keepGps by remember { mutableStateOf(defaultKeepGps) }
    var keepThumbnail by remember { mutableStateOf(defaultKeepThumbnail) }
    var mode by remember(defaultMode) {
        mutableStateOf(if (defaultMode in destinations) defaultMode else CompressOutputMode.SAVE_AS)
    }
    var remember by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ink.surface,
            shape = ShapeTokens.card,
            border = BorderStroke(1.dp, ink.outline)
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text("元数据净化", style = TypeTokens.section.copy(color = ink.textPrimary))
                Spacer(Modifier.height(4.dp))
                Text(
                    fileName,
                    style = TypeTokens.meta.copy(color = ink.textSecondary),
                    maxLines = 1
                )

                if (!supported) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "该格式暂不支持净化（一期仅 JPEG/PNG/WebP；RAW/HEIC/视频不处理）",
                        style = TypeTokens.body.copy(color = ink.danger)
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                        TextButton(onClick = onDismiss) {
                            Text("知道了", style = TypeTokens.section, color = ink.accent)
                        }
                    }
                    return@Surface
                }

                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    // ---- 检测摘要卡 ----
                    Spacer(Modifier.height(12.dp))
                    Text("检测摘要", style = TypeTokens.section.copy(color = ink.textPrimary))
                    Spacer(Modifier.height(6.dp))
                    if (willRemove.isNotEmpty()) {
                        Text(
                            "发现可移除：" + willRemove.joinToString("、"),
                            style = TypeTokens.body.copy(color = ink.textPrimary)
                        )
                    } else {
                        Text(
                            "未发现清单内可移除元数据",
                            style = TypeTokens.body.copy(color = ink.textSecondary)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "保留标准拍摄参数（机型/镜头/时间/曝光/ISO/焦距/白平衡/闪光/EV/方向/尺寸/色彩空间）",
                        style = TypeTokens.meta.copy(color = ink.textSecondary)
                    )
                    if (inventory.items.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        inventory.items.forEach { item ->
                            Text(
                                "· ${item.label}（${item.markerOrChunk}）",
                                style = TypeTokens.meta.copy(color = ink.textSecondary)
                            )
                        }
                    }

                    // ---- 开关 ----
                    Spacer(Modifier.height(12.dp))
                    SwitchRow(
                        label = "保留 GPS 定位信息",
                        checked = keepGps,
                        onChecked = { keepGps = it }
                    )
                    SwitchRow(
                        label = "保留内嵌缩略图",
                        checked = keepThumbnail,
                        onChecked = { keepThumbnail = it }
                    )

                    // ---- 输出方式（复用 §16.8 压缩三态语义）----
                    Spacer(Modifier.height(10.dp))
                    Text("输出方式", style = TypeTokens.section.copy(color = ink.textPrimary))
                    destinations.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { mode = option }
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
                            Text(option.label, style = TypeTokens.body.copy(color = ink.textPrimary))
                        }
                    }
                    if (mode == CompressOutputMode.OVERWRITE) {
                        Text(
                            "原图将移入回收站（可恢复），净化产物占用原路径",
                            style = TypeTokens.meta.copy(color = ink.danger)
                        )
                    } else {
                        Text(
                            "原图保留，另存一份净化产物",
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
                        Text("记住此方式，不再提醒", style = TypeTokens.body.copy(color = ink.textPrimary))
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ink.outline, thickness = 1.dp)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = TypeTokens.body.copy(color = ink.textSecondary))
                    }
                    TextButton(onClick = { onConfirm(keepGps, keepThumbnail, mode, remember) }) {
                        Text("开始净化", style = TypeTokens.section.copy(color = ink.accent))
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val ink = myPhoto()
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChecked(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChecked,
            colors = CheckboxDefaults.colors(
                checkedColor = ink.accent,
                uncheckedColor = ink.textSecondary
            )
        )
        Text(label, style = TypeTokens.body.copy(color = ink.textPrimary))
    }
}
