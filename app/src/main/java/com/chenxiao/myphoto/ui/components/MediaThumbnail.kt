package com.chenxiao.myphoto.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.media.preview.RawPreviewModel
import java.io.File

/**
 * 统一的 Coil 加载模型（P1 网格 / P3 列表 / P5 详情共用）：
 * RAW → [RawPreviewModel]（内嵌预览 Fetcher）；其余 → File（GIF 走 AnimatedImageDecoder、视频走 VideoFrameDecoder）。
 */
fun mediaCoilModel(item: MediaItem): Any =
    if (item.category == Categories.RAW) RawPreviewModel(item) else File(item.path)

/**
 * 缩略图内存缓存键（网格 / 列表共用同一键，Coil 按尺寸校验：小图可复用大图、大图不命中小图）。
 * 详情页大图以此作 [coil3.request.ImageRequest.Builder.placeholderMemoryCacheKey]，打开时先显示缩略图再淡入原图，不闪黑。
 */
fun thumbnailCacheKey(item: MediaItem): String = "thumb:${item.path}"

/**
 * 缩略图（网格格 / 列表行 56dp）：
 * RAW 预览提取失败 → 占位图标（UI 规格 §6「预览提取失败」），其余格式加载失败保持 outline 底色。
 */
@Composable
fun MediaThumbnail(
    item: MediaItem,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val isRaw = item.category == Categories.RAW
    val placeholderPainter = if (isRaw) rememberVectorPainter(Icons.Outlined.Image) else null
    AsyncImage(
        model = ImageRequest.Builder(context)
            .data(mediaCoilModel(item))
            .memoryCacheKey(thumbnailCacheKey(item))
            .build(),
        contentDescription = item.fileName,
        contentScale = contentScale,
        error = placeholderPainter,
        modifier = modifier
    )
}
