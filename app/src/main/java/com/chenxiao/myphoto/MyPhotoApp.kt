package com.chenxiao.myphoto

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.media.preview.RawPreviewFetcher
import com.chenxiao.myphoto.media.preview.RawPreviewKeyer
import com.chenxiao.myphoto.media.raw.RawPreviewCache
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Application，Hilt 入口（方案书 §13）。
 * - WorkManager：HiltWorkerFactory（ScanWorker / 后续 CompressWorker 注入）
 * - Coil 3：SingletonImageLoader.Factory 注册 GIF（AC4 动图）与视频帧（视频缩略图）解码器；
 *   crossfade 淡入（UI 规格 §2.5）
 * - RAW 嵌入预览（M3-T1）：RawPreviewKeyer + RawPreviewFetcher（TIFF 内嵌 JPEG，内存+磁盘缓存）
 * - M7 附带：启动时执行回收站目录迁移（Android/media → MyPhoto/.trash，IO 线程，失败不阻塞启动）
 */
@HiltAndroidApp
class MyPhotoApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var rawPreviewCache: RawPreviewCache

    @Inject
    lateinit var trashRepository: TrashRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            runCatching { trashRepository.migrateLegacyTrash() }
                .onSuccess { if (it.moved > 0 || it.failed > 0)
                    Log.i(TAG, "回收站目录迁移：成功 ${it.moved} 项，失败 ${it.failed} 项") }
                .onFailure { Log.w(TAG, "回收站目录迁移异常", it) }
        }
    }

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

    companion object {
        private const val TAG = "MyPhotoApp"
    }
}
