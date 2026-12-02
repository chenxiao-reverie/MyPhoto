package com.chenxiao.myphoto

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.chenxiao.myphoto.media.preview.RawPreviewFetcher
import com.chenxiao.myphoto.media.preview.RawPreviewKeyer
import com.chenxiao.myphoto.media.raw.RawPreviewCache
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application，Hilt 入口（方案书 §13）。
 * - WorkManager：HiltWorkerFactory（ScanWorker / 后续 CompressWorker 注入）
 * - Coil 3：SingletonImageLoader.Factory 注册 GIF（AC4 动图）与视频帧（视频缩略图）解码器；
 *   crossfade 淡入（UI 规格 §2.5）
 * - RAW 嵌入预览（M3-T1）：RawPreviewKeyer + RawPreviewFetcher（TIFF 内嵌 JPEG，内存+磁盘缓存）
 */
@HiltAndroidApp
class MyPhotoApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var rawPreviewCache: RawPreviewCache

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())   // ImageDecoder（API 28+）
                } else {
                    add(GifDecoder.Factory())             // Movie 兜底（minSdk 33 实际走不到）
                }
                add(VideoFrameDecoder.Factory())
                add(RawPreviewKeyer())
                add(RawPreviewFetcher.Factory(rawPreviewCache))
            }
            .crossfade(true)
            .build()
}
