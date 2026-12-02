package com.chenxiao.myphoto.media.compress

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.FitModes
import com.chenxiao.myphoto.data.db.PhotoFormats
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 图片压缩管线（M6-T1，D16 / 方案书 §16.8）：
 * inSampleSize 降采样 → SCALE/CROP 缩放 → 质量迭代（q≥40、≤6 轮）→ EXIF 方向回写。
 * 纯算法在 QualityIterations，本类只做 Android Bitmap/IO 编排。
 */
@Singleton
class ImageCompressor @Inject constructor() {

    data class Result(
        val success: Boolean,
        val outputPath: String? = null,
        val beforeBytes: Long = 0,
        val afterBytes: Long = 0,
        val quality: Int = 0,
        val rounds: Int = 0,
        val error: String? = null
    )

    /**
     * 压缩单张图片。
     * @param srcPath 源文件（只读）
     * @param template 发布压缩模板（照片参数）
     * @param outFile 输出文件（由调用方按输出三态决定路径；本方法覆盖写入）
     */
    fun compress(srcPath: String, template: CompressTemplate, outFile: File): Result {
        val src = File(srcPath)
        if (!src.exists()) return Result(false, error = "源文件不存在：$srcPath")
        val before = src.length()

        // ---- 1. 读 EXIF 方向 + 原图尺寸（inJustDecodeBounds，不解码整图）----
        val orientation = runCatching {
            ExifInterface(srcPath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(srcPath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return Result(false, beforeBytes = before, error = "无法解析图片尺寸")

        // 方向 5–8 需把宽高对调后再算采样/缩放
        val rotate90 = orientation in setOf(
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE
        )
        val wide = if (rotate90) srcH else srcW
        val high = if (rotate90) srcW else srcH

        // ---- 2. inSampleSize 降采样 ----
        val sample = QualityIterations.inSampleSize(wide, high, template.targetWidth, template.targetHeight)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(srcPath, decodeOpts)
            ?: return Result(false, beforeBytes = before, error = "解码失败")

        return try {
            // ---- 3. 方向矩阵（先旋转，保证后续 CROP 在正确朝向上做）----
            val oriented = applyOrientation(decoded, orientation)
            val ow = oriented.width
            val oh = oriented.height

            // ---- 4. SCALE / CROP 缩放 ----
            val scaled = when (template.fitMode) {
                FitModes.CROP -> {
                    val rect = QualityIterations.cropRect(ow, oh, template.targetWidth, template.targetHeight)
                    val (tw, th) = QualityIterations.cropTo(ow, oh, template.targetWidth, template.targetHeight)
                    Bitmap.createBitmap(oriented, rect.left, rect.top, rect.width, rect.height)
                        .let { cropped ->
                            if (tw > 0 && th > 0 && (tw != cropped.width || th != cropped.height)) {
                                Bitmap.createScaledBitmap(cropped, tw, th, true).also { cropped.recycle() }
                            } else cropped
                        }
                }
                else -> {
                    val (tw, th) = QualityIterations.scaleTo(ow, oh, template.targetWidth, template.targetHeight)
                    if (tw > 0 && th > 0 && (tw != ow || th != oh)) {
                        Bitmap.createScaledBitmap(oriented, tw, th, true)
                    } else oriented
                }
            }

            try {
                // ---- 5. 质量迭代（q≥40，≤6 轮）----
                val format = if (template.photoFormat == PhotoFormats.WEBP) {
                    Bitmap.CompressFormat.WEBP
                } else Bitmap.CompressFormat.JPEG
                val startQ = template.jpegQuality.coerceIn(QualityIterations.MIN_QUALITY, 95)
                val targetKb = template.targetSizeKb

                val encoded = encodeIteratively(scaled, format, startQ, targetKb, outFile)
                if (encoded.bytes <= 0L) {
                    Result(false, beforeBytes = before, error = "编码失败")
                } else {
                    // ---- 6. EXIF 方向回写：压缩后像素已按方向落地，写回 NORMAL 避免二次旋转 ----
                    writeExif(outFile)
                    Result(
                        success = true,
                        outputPath = outFile.path,
                        beforeBytes = before,
                        afterBytes = encoded.bytes,
                        quality = encoded.quality,
                        rounds = encoded.rounds
                    )
                }
            } finally {
                if (scaled !== oriented) scaled.recycle()
                oriented.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    private data class Encoded(val bytes: Long, val quality: Int, val rounds: Int)

    /** 质量迭代：复用纯算法决策 q，sizeAtQuality 回调执行真实编码（每轮写出覆盖 outFile） */
    private fun encodeIteratively(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        startQ: Int,
        targetKb: Int,
        outFile: File
    ): Encoded {
        // targetKb<=0 时 solve 不调用回调（无体积目标），需先按起始质量编码一次
        if (targetKb <= 0) {
            return Encoded(encodeTo(bitmap, format, startQ, outFile), startQ, 0)
        }
        val result = QualityIterations.solve(startQ, targetKb) { q ->
            (encodeTo(bitmap, format, q, outFile) / 1024L).toInt()
        }
        // solve 内 sizeAtQuality 已按最终 q 写过 outFile，字节数重新读取即可
        return Encoded(outFile.length(), result.quality, result.rounds)
    }

    private fun encodeTo(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int, outFile: File): Long {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(format, quality, out)
        }
        return outFile.length()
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
            // 镜像类方向：TRANSPOSE 先转置、TRANSVERSE 先旋转再翻转，简化为旋转+水平翻转
            if (orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                postScale(-1f, 1f)
            }
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { bitmap.recycle() }
    }

    /**
     * 方向回写：像素已按方向转正 → 写 NORMAL 避免播放器二次旋转。
     * 原拍摄参数的保留由 M7 元数据净化负责；压缩产物仅写必要的方向与软件标记。
     */
    private fun writeExif(outFile: File) {
        runCatching {
            val exif = ExifInterface(outFile.path)
            exif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "MyPhoto-compress")
            exif.saveAttributes()
        }
    }
}
