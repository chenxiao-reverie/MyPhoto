package com.chenxiao.myphoto.media.preview

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.media.raw.RawPreviewCache
import okio.Buffer
import java.io.IOException

/**
 * RAW 嵌入预览的 Coil 接入（方案书 §13 media/preview：Coil + 自定义 Keyer/Fetcher）。
 * UI 层对 RAW 项传 [RawPreviewModel]（而非 File），由本 Fetcher 取内嵌 JPEG 字节喂给解码器；
 * 网格/P3 列表/P5 详情同一模型，共享内存 + 磁盘缓存（Key = path + dateModified）。
 */
data class RawPreviewModel(val path: String, val dateModified: Long) {
    constructor(item: MediaItem) : this(item.path, item.dateModified)
}

class RawPreviewKeyer : Keyer<RawPreviewModel> {
    override fun key(data: RawPreviewModel, options: Options): String =
        "raw-preview|${data.path}|${data.dateModified}"
}

class RawPreviewFetcher private constructor(
    private val model: RawPreviewModel,
    private val options: Options,
    private val cache: RawPreviewCache
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val bytes = cache.load(model.path, model.dateModified)
            ?: throw IOException("RAW preview not available: ${model.path}")
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val cache: RawPreviewCache) : Fetcher.Factory<RawPreviewModel> {
        override fun create(
            data: RawPreviewModel,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = RawPreviewFetcher(data, options, cache)
    }
}
