package com.chenxiao.myphoto.media.compress

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.chenxiao.myphoto.media.raw.RawPreviewExtractor
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * RAW 导出 JPG（M6-T6，D17 / 方案书 §16.8）：
 * 取 RAW 内嵌最大预览（一期不做 LibRaw 全分辨率）→ 明确分辨率 → q90 重新编码 → 方向回写。
 * 弹窗明示分辨率由 UI（CompressConfirmDialog.rawExport）负责；本类只产出文件与真实尺寸。
 */
@Singleton
class ExportJpg @Inject constructor() {

    data class Result(
        val success: Boolean,
        val outputPath: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val beforeBytes: Long = 0,
        val afterBytes: Long = 0,
        val error: String? = null
    )

    /** 只读探测内嵌预览分辨率，供确认弹窗明示（不写文件） */
    fun previewSize(rawPath: String): Pair<Int, Int>? =
        RawPreviewExtractor.extract(File(rawPath))?.let { it.width to it.height }

    fun export(rawPath: String, outFile: File): Result {
        val raw = File(rawPath)
        if (!raw.exists()) return Result(false, error = "RAW 文件不存在")
        val preview = RawPreviewExtractor.extract(raw)
            ?: return Result(false, error = "无法提取 RAW 内嵌预览")
        val src = BitmapFactory.decodeByteArray(preview.jpeg, 0, preview.jpeg.size)
            ?: return Result(false, error = "内嵌预览解码失败")

        return try {
            // 按 EXIF 方向转正（与 ImageCompressor 同口径）
            val oriented = applyOrientation(src, preview.orientation)
            val outW = oriented.width
            val outH = oriented.height
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { stream ->
                oriented.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            }
            runCatching {
                val exif = ExifInterface(outFile.path)
                exif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString()
                )
                exif.saveAttributes()
            }
            Result(
                success = true, outputPath = outFile.path,
                width = outW, height = outH,
                beforeBytes = raw.length(), afterBytes = outFile.length()
            )
        } catch (t: Throwable) {
            Result(false, error = "导出失败：${t.message}")
        } finally {
            src.recycle()
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 180f
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply {
            postRotate(degrees)
            if (orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            ) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { bitmap.recycle() }
    }
}
