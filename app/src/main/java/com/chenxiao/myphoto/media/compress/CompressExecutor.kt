package com.chenxiao.myphoto.media.compress

import com.chenxiao.myphoto.data.compress.CompressOutputPolicy
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 压缩执行器（M6-T4）：按类别分派图片/视频管线 + 输出三态落盘。
 * RAW 不压缩（D17），由 ExportJpg 单独处理（M6-T6）。
 */
@Singleton
class CompressExecutor @Inject constructor(
    private val imageCompressor: ImageCompressor,
    private val videoTranscoder: VideoTranscoder,
    private val outputPolicy: CompressOutputPolicy
) {

    data class Result(val success: Boolean, val beforeBytes: Long, val afterBytes: Long, val error: String? = null)

    suspend fun execute(
        sourcePath: String,
        category: String,
        mediaItemId: Long,
        template: CompressTemplate,
        requestedMode: CompressOutputMode? = null
    ): Result {
        val before = File(sourcePath).length()
        when (category) {
            Categories.RAW -> return Result(false, before, 0, "RAW 不参与压缩，请使用「导出 JPG」")
            Categories.VIDEO -> { /* 视频走下分派 */ }
            else -> { /* 图片走下分派 */ }
        }

        val plan = outputPolicy.planFor(sourcePath, requestedMode)
        // 覆盖模式：先把原图移入回收站（可逆），再写到原路径
        if (plan.trashOriginal) {
            val moved = outputPolicy.prepareOverwrite(mediaItemId)
            if (moved.failed > 0) {
                return Result(false, before, 0, "原图移入回收站失败：${moved.error}")
            }
        }

        val outFile = File(plan.tempPath)
        val pipeline = if (category == Categories.VIDEO) {
            videoTranscoder.transcode(sourcePath, template, outFile).let {
                if (it.success) ImageCompressor.Result(true, it.outputPath, before, File(it.outputPath!!).length())
                else ImageCompressor.Result(false, error = it.error)
            }
        } else {
            imageCompressor.compress(sourcePath, template, outFile)
        }

        if (!pipeline.success) {
            return Result(false, before, 0, pipeline.error)
        }

        // 临时文件 → 最终路径（覆盖模式时原图已在回收站，这里原子搬到原路径）
        val final = File(plan.finalPath)
        if (outFile.path != final.path) {
            final.parentFile?.mkdirs()
            if (final.exists()) final.delete()
            val moved = outFile.renameTo(final) || try {
                outFile.copyTo(final, overwrite = true)
                outFile.delete()
                true
            } catch (t: Throwable) {
                return Result(false, before, 0, "落盘失败：${t.message}")
            }
            if (!moved) return Result(false, before, 0, "落盘失败：无法写入最终路径")
        }
        return Result(true, before, final.length())
    }
}
