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
import androidx.media3.effect.ScaleAndRotateTransformation
import com.chenxiao.myphoto.data.db.CompressTemplate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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

    data class Probe(val error: String? = null, val width: Int = 0, val height: Int = 0)

    private fun probe(sourcePath: String): Probe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(sourcePath)
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
            if (mime.contains("dolby", true)) {
                return Probe(error = "杜比视界视频暂不支持转码（M6-T0 实测 Muxer error）")
            }
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            Probe(width = w, height = h)
        } catch (t: Throwable) {
            Probe(error = "无法读取视频编码：${t.message}")
        } finally {
            retriever.release()
        }
    }

    fun isSupported(sourcePath: String): String? = probe(sourcePath).error

    suspend fun transcode(sourcePath: String, template: CompressTemplate, outFile: File): Result {
        val probed = probe(sourcePath)
        probed.error?.let { return Result(false, error = it) }
        if (template.videoWidth <= 0 && template.videoHeight <= 0) {
            return Result(false, error = "模板未启用视频转码")
        }
        val src = File(sourcePath)
        if (!src.exists()) return Result(false, error = "源文件不存在")
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        // 按模板目标等比缩放（保构图不拉伸）：单维为 0 时按比例推算；源无尺寸信息则不缩放
        val scaleEffect = if (probed.width > 0 && probed.height > 0) {
            val wantW = if (template.videoWidth > 0) template.videoWidth else {
                (probed.width * template.videoHeight.toFloat() / probed.height).toInt()
            }
            val wantH = if (template.videoHeight > 0) template.videoHeight else {
                (probed.height * template.videoWidth.toFloat() / probed.width).toInt()
            }
            val sx = wantW.toFloat() / probed.width
            val sy = wantH.toFloat() / probed.height
            val uniform = minOf(sx, sy)
            if (uniform in 0.01f..0.999f) {
                ScaleAndRotateTransformation.Builder().setScale(uniform, uniform).build()
            } else null
        } else null

        val bitrate = template.videoBitrateMbps * 1_000_000
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(bitrate).build()
            )
            .build()

        // Media3 Transformer 要求在主 Looper 线程构建/访问（M6 真机验证：IO 线程报
        // "Transformer is accessed on the wrong thread"）；实际编码由 Transformer 自身在后台完成。
        return withContext(Dispatchers.Main) { suspendCancellableCoroutine { cont ->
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
                val transformerBuilder = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                val itemBuilder = EditedMediaItem.Builder(MediaItem.fromUri(sourcePath))
                if (scaleEffect != null) {
                    // Media3 推荐在 EditedMediaItem 上挂 Effects（对旋转视频的缩放更可靠）
                    itemBuilder.setEffects(
                        androidx.media3.transformer.Effects(emptyList(), listOf(scaleEffect))
                    )
                }
                transformer = transformerBuilder.build()
                    .also { it.start(itemBuilder.build(), outFile.path) }
            } catch (t: Throwable) {
                cont.resume(Result(false, error = "${t.javaClass.simpleName}: ${t.message}"))
            }
            cont.invokeOnCancellation { runCatching { transformer?.cancel() } }
        } }
    }
}
