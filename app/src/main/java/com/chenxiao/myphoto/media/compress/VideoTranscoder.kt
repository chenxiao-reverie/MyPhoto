package com.chenxiao.myphoto.media.compress

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.chenxiao.myphoto.data.db.CompressTemplate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * 视频转码（M6-T4，D15 / 方案书 §16.8）：Media3 Transformer 封装。
 * M6-T0 限制：杜比视界（video/dolby-vision）经 Transformer 会 7001 Muxer error，
 * 前置用 MediaMetadataRetriever 识别 codec，不支持的类型直接返回失败原因，不进 Transformer。
 */
@Singleton
class VideoTranscoder @Inject constructor(@ApplicationContext private val context: Context) {

    data class Result(val success: Boolean, val outputPath: String? = null, val error: String? = null)

    fun isSupported(sourcePath: String): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(sourcePath)
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
            if (mime.contains("dolby", true)) {
                "杜比视界视频暂不支持转码（M6-T0 实测 Muxer error）"
            } else null
        } catch (t: Throwable) {
            "无法读取视频编码：${t.message}"
        } finally {
            retriever.release()
        }
    }

    suspend fun transcode(sourcePath: String, template: CompressTemplate, outFile: File): Result {
        isSupported(sourcePath)?.let { return Result(false, error = it) }
        if (template.videoWidth <= 0 && template.videoHeight <= 0) {
            return Result(false, error = "模板未启用视频转码")
        }
        val src = File(sourcePath)
        if (!src.exists()) return Result(false, error = "源文件不存在")
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        val bitrate = template.videoBitrateMbps * 1_000_000
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(bitrate).build()
            )
            .build()

        return suspendCancellableCoroutine { cont ->
            var transformer: Transformer? = null
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: androidx.media3.transformer.Composition, result: ExportResult) {
                    val ok = outFile.exists() && outFile.length() > 0
                    cont.resume(
                        if (ok) Result(true, outFile.path)
                        else Result(false, error = "转码输出为空")
                    )
                }
                override fun onError(
                    composition: androidx.media3.transformer.Composition,
                    result: ExportResult,
                    e: ExportException
                ) {
                    cont.resume(Result(false, error = "${e.errorCode} ${e.message}"))
                }
            }
            try {
                transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()
                    .also { it.start(EditedMediaItem.Builder(MediaItem.fromUri(sourcePath)).build(), outFile.path) }
            } catch (t: Throwable) {
                cont.resume(Result(false, error = "${t.javaClass.simpleName}: ${t.message}"))
            }
            cont.invokeOnCancellation { runCatching { transformer?.cancel() } }
        }
    }
}
