package com.chenxiao.myphoto.ui.detail

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.template.TemplateDraftCodec
import com.chenxiao.myphoto.media.exif.ExifReader
import com.chenxiao.myphoto.ui.common.Format
import com.chenxiao.myphoto.ui.gallery.formatDuration
import com.chenxiao.myphoto.ui.theme.ShapeTokens
import com.chenxiao.myphoto.ui.theme.SpacingTokens
import com.chenxiao.myphoto.ui.theme.TypeTokens
import com.chenxiao.myphoto.ui.theme.myPhoto

/** P5 EXIF 面板状态（M3-T5）：loading 期间显示占位，info=null 表示读取失败 → 仅文件信息组 */
data class ExifUiState(
    val itemId: Long = -1,
    val loading: Boolean = true,
    val info: ExifReader.ExifFullInfo? = null
)

/**
 * P5 EXIF 面板（UI 规格 §5，M3-T5）：
 * - 拍摄参数组：机型 / 镜头 / 焦距（手机显示「8.6mm（等效 23mm）」，A7C 显示「41mm」）/ 光圈 / 快门 / ISO / 曝光补偿 / 白平衡 / 闪光灯 / 拍摄时间
 * - 文件信息组：格式 / 大小 / 分辨率 / 时长（视频）/ 路径（长按复制 → Toast「已复制」）
 * - 位置组：默认折叠（D12），点击展开经纬度（+ 海拔），再点折叠
 * - 无 EXIF（含读取失败）：仅文件信息组 + 首行「此文件不包含拍摄参数」
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExifSheet(
    item: MediaItem,
    state: ExifUiState,
    onDismiss: () -> Unit
) {
    val ink = myPhoto()
    // 只保留全展开锚点：内容高度变化（展开位置）时 M3 会重算锚点并重新 show()，
    // 有半展开锚点就会从全展开弹回半屏；信息面板本身也无需半屏态
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ShapeTokens.sheetTop,
        containerColor = ink.surface,
        scrimColor = ink.overlayScrims
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SpacingTokens.pageMargin)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = item.fileName,
                style = TypeTokens.section,
                color = ink.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))

            when {
                state.loading -> {
                    Row(
                        modifier = Modifier.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("读取拍摄参数…", style = TypeTokens.body, color = ink.textSecondary)
                    }
                }
                state.info == null || !state.info.hasPhotoParams -> {
                    Text(
                        "此文件不包含拍摄参数",
                        style = TypeTokens.body,
                        color = ink.textSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    FileInfoGroup(item)
                }
                else -> {
                    PhotoParamsGroup(state.info!!)
                    Spacer(Modifier.height(20.dp))
                    FileInfoGroup(item)
                    Spacer(Modifier.height(20.dp))
                    LocationGroup(state.info!!)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val ink = myPhoto()
    Text(text, style = TypeTokens.section, color = ink.textPrimary)
    Spacer(Modifier.height(4.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    label: String,
    value: String?,
    onLongClick: (() -> Unit)? = null
) {
    val ink = myPhoto()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = {}, onLongClick = onLongClick)
                } else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = TypeTokens.meta,
            color = ink.textSecondary,
            modifier = Modifier.width(72.dp)
        )
        Text(
            text = value ?: "—",
            style = TypeTokens.body,
            color = ink.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = if (label == "路径") 2 else 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PhotoParamsGroup(info: ExifReader.ExifFullInfo) {
    SectionTitle("拍摄参数")
    InfoRow("机型", ExifReader.formatCamera(info.make, info.model))
    InfoRow("镜头", info.lensModel)
    InfoRow("焦距", ExifReader.formatFocal(info.focalLengthMm, info.focalLen35mm))
    InfoRow("光圈", info.aperture?.let { "F${it}" })
    InfoRow("快门", info.shutterSpeed)
    InfoRow("ISO", info.iso?.toString())
    InfoRow("曝光补偿", ExifReader.formatExposureBias(info.exposureBias))
    InfoRow("白平衡", info.whiteBalance)
    InfoRow("闪光灯", info.flash)
    InfoRow("拍摄时间", info.dateTimeOriginal?.let { ExifReader.formatTakenTime(it) })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileInfoGroup(item: MediaItem) {
    val context = LocalContext.current
    SectionTitle("文件信息")
    InfoRow(
        "格式",
        TemplateDraftCodec.categoryLabels[item.category] ?: item.category +
            (item.fileName.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { " · ${it.uppercase()}" } ?: "")
    )
    InfoRow("大小", Format.bytes(item.sizeBytes))
    val w = item.width.takeIf { it > 0 }
    val h = item.height.takeIf { it > 0 }
    InfoRow("分辨率", if (w != null && h != null) Format.resolution(w, h) else null)
    if (item.category == Categories.VIDEO) {
        InfoRow("时长", if (item.durationMs > 0) formatDuration(item.durationMs) else null)
    }
    if (item.isLive) {
        InfoRow("动态照片", "live（${item.liveFormat}）")
    }
    InfoRow("路径", item.path, onLongClick = {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("path", item.path))
        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    })
}

@Composable
private fun LocationGroup(info: ExifReader.ExifFullInfo) {
    val ink = myPhoto()
    if (info.latitude == null || info.longitude == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    SectionTitle("位置")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .clickable { expanded = !expanded },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (expanded) "收起位置信息" else "位置信息（点击展开）",
            style = TypeTokens.body,
            color = ink.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = if (expanded) "收起" else "展开",
            tint = ink.textSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
    if (expanded) {
        Text(
            text = ExifReader.formatGps(info.latitude, info.longitude),
            style = TypeTokens.body,
            color = ink.textPrimary
        )
        info.altitude?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = ExifReader.formatAltitude(it),
                style = TypeTokens.body,
                color = ink.textPrimary
            )
        }
    }
}
