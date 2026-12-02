package com.chenxiao.myphoto.data.scanner

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Environment
import androidx.exifinterface.media.ExifInterface
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.media.exif.ExifReader
import com.chenxiao.myphoto.media.live.MotionPhotoParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.io.path.extension
import kotlin.io.path.name

/**
 * MediaScanner（方案书 §16.1）：
 * Files.walkFileTree 全库扫描 → 白名单过滤 → live 检测（§16.3）+ EXIF 统计字段快提（§16.7）
 * → 增量比对（dateModified + sizeBytes）→ 分批入库。
 * 失败静默（R6）：单文件异常不中断整体扫描。
 */
@Singleton
class MediaScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaDao: MediaDao
) {

    data class ScanResult(
        val scannedFiles: Int,   // 磁盘上扫描到的白名单内文件数
        val inserted: Int,
        val updated: Int,
        val removed: Int,
        val totalInDb: Int
    )

    /** 增量扫描。onProgress 携带 (已处理计数, 本次需处理总数)，UI 显示「x / y」。 */
    suspend fun scan(
        rootDirPaths: List<String> = FileClassifier.defaultScanDirs,
        onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): ScanResult {
        // ---- 阶段 1：遍历文件系统（快，不解析） ----
        val scanned = mutableListOf<RawFile>()
        val roots = rootDirPaths.map(::File).filter { it.isDirectory && it.canRead() }
        for (root in roots) {
            try {
                Files.walkFileTree(
                    root.toPath(),
                    setOf(),
                    Int.MAX_VALUE,
                    object : SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                            return if (FileClassifier.isExcludedDir(dir.name, dir.toString())) {
                                FileVisitResult.SKIP_SUBTREE
                            } else {
                                FileVisitResult.CONTINUE
                            }
                        }

                        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                            // 跳过隐藏文件：小米相册软删除会把原图原地改名为 .IMG_xxx/.VID_xxx（回收站期），
                            // 不入库即可让原路径行被 toRemove 清掉，恢复后（去点）再重新入库。
                            val name = file.name
                            if (name.startsWith(".")) return FileVisitResult.CONTINUE
                            val ext = file.extension.lowercase()
                            val category = FileClassifier.categoryOf(ext)
                            if (category != null && attrs.isRegularFile && attrs.size() > 0) {
                                val f = file.toFile()
                                scanned += RawFile(
                                    path = file.toString(),
                                    parentDir = file.parent?.toString() ?: "",
                                    fileName = f.name,
                                    ext = ext,
                                    baseCategory = category,
                                    sizeBytes = attrs.size(),
                                    dateModified = attrs.lastModifiedTime().toMillis()
                                )
                            }
                            return FileVisitResult.CONTINUE
                        }

                        override fun visitFileFailed(file: Path?, exc: IOException?): FileVisitResult =
                            FileVisitResult.CONTINUE // 失败静默（R6）
                    }
                )
            } catch (_: Exception) {
                // 根目录异常静默，继续下一个根
            }
        }

        // ---- 阶段 2：增量比对（§16.1：dateModified + sizeBytes） ----
        val existing = mediaDao.allFingerprints().associateBy { it.path }
        val scannedByPath = scanned.associateBy { it.path }

        val toInsert = mutableListOf<RawFile>()
        val toUpdate = mutableListOf<RawFile>()
        for (raw in scanned) {
            val old = existing[raw.path]
            when {
                old == null -> toInsert += raw
                old.dateModified != raw.dateModified || old.sizeBytes != raw.sizeBytes ->
                    if (!old.trashed) toUpdate += raw
                // 未变化且未回收 → 跳过；未变化但 trashed（恢复态的旧行）也跳过，等恢复流程处理
            }
        }
        // 磁盘已消失且未在回收站的行 → 删除（外部删除的文件）
        val toRemove = existing.values.filter { fp ->
            !fp.trashed && fp.path !in scannedByPath
        }

        // ---- 阶段 3：逐文件提取元数据（EXIF / live / 视频属性），分批入库 ----
        var processed = 0
        val batchSize = 500
        val newRows = mutableListOf<MediaItem>()
        val updateRows = mutableListOf<MediaItem>()
        var insertedCount = 0
        var updatedCount = 0

        val total = toInsert.size + toUpdate.size
        if (total == 0 && toRemove.isEmpty()) {
            // 快速路径：无变化
            return ScanResult(
                scannedFiles = scanned.size,
                inserted = 0,
                updated = 0,
                removed = 0,
                totalInDb = mediaDao.totalCount() - toRemove.size
            )
        }

        suspend fun flush() {
            if (newRows.isNotEmpty()) {
                mediaDao.insertAll(newRows)
                insertedCount += newRows.size
                newRows.clear()
            }
            if (updateRows.isNotEmpty()) {
                mediaDao.updateAll(updateRows)
                updatedCount += updateRows.size
                updateRows.clear()
            }
            onProgress(processed, total)
        }

        for (raw in toInsert) {
            newRows += buildItem(raw, existingId = null)
            processed++
            if (newRows.size >= batchSize) flush()
        }
        for (raw in toUpdate) {
            updateRows += buildItem(raw, existingId = existing[raw.path]?.id)
            processed++
            if (updateRows.size >= batchSize) flush()
        }
        flush()

        if (toRemove.isNotEmpty()) {
            mediaDao.deleteByPaths(toRemove.map { it.path })
        }

        return ScanResult(
            scannedFiles = scanned.size,
            inserted = insertedCount,
            updated = updatedCount,
            removed = toRemove.size,
            totalInDb = mediaDao.totalCount()
        )
    }

    // ---- 元数据构建 ----

    private fun buildItem(raw: RawFile, existingId: Long?): MediaItem {
        var category = raw.baseCategory
        var width = 0
        var height = 0
        var durationMs = 0L
        var dateTaken = raw.dateModified
        var isLive = false
        var liveOffset = 0L
        var liveLength = 0L
        var liveFormat: String? = null
        var make: String? = null
        var model: String? = null
        var lens: String? = null
        var focal35: Int? = null
        var aperture: Double? = null
        var shutter: String? = null
        var iso: Int? = null
        var focalBand: String? = null

        val file = File(raw.path)
        when (category) {
            Categories.VIDEO -> {
                readVideoMeta(file)?.let { v ->
                    width = v.width; height = v.height; durationMs = v.durationMs
                }
            }
            Categories.PHOTO, Categories.RAW -> {
                // EXIF 快提（只读头段，失败留 null 不重试）
                if (raw.ext in FileClassifier.exifExts) {
                    val info = ExifReader.readQuickInfo(file)
                    make = info.cameraMake
                    model = info.cameraModel
                    lens = info.lensModel
                    focal35 = info.focalLen35mm
                    aperture = info.aperture
                    shutter = info.shutterSpeed
                    iso = info.iso
                    focalBand = FocalBands.of(info.focalLen35mm)
                    var w = info.width ?: 0
                    var h = info.height ?: 0
                    if (info.orientation >= ExifInterface.ORIENTATION_TRANSPOSE) {
                        val t = w; w = h; h = t
                    }
                    width = w; height = h
                    info.dateTakenEpochMs?.let { dateTaken = it }
                }
                // live 四级识别（§16.3，仅照片类扩展）
                if (raw.ext in FileClassifier.liveDetectExts) {
                    val live = MotionPhotoParser.parse(file)
                    if (live != null) {
                        isLive = true
                        category = Categories.LIVE_PHOTO
                        liveOffset = live.offset
                        liveLength = live.length
                        liveFormat = live.format
                    }
                }
            }
        }

        return MediaItem(
            id = existingId ?: 0,
            path = raw.path,
            parentDir = raw.parentDir,
            fileName = raw.fileName,
            ext = raw.ext,
            category = category,
            sizeBytes = raw.sizeBytes,
            width = width,
            height = height,
            durationMs = durationMs,
            dateTaken = dateTaken,
            dateModified = raw.dateModified,
            isLive = isLive,
            liveVideoOffset = liveOffset,
            liveVideoLength = liveLength,
            liveFormat = liveFormat,
            cameraMake = make,
            cameraModel = model,
            lensModel = lens,
            focalLen35mm = focal35,
            focalBand = focalBand,
            aperture = aperture,
            shutterSpeed = shutter,
            iso = iso
        )
    }

    private data class RawFile(
        val path: String,
        val parentDir: String,
        val fileName: String,
        val ext: String,
        val baseCategory: String,
        val sizeBytes: Long,
        val dateModified: Long
    )

    private data class VideoMeta(val width: Int, val height: Int, val durationMs: Long)

    private fun readVideoMeta(file: File): VideoMeta? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val d = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            // 旋转 90°/270° 的竖拍视频：索引存显示尺寸（宽高对调），与缩略图/ExoPlayer 展示一致（M3-T4）
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val swap = rotation == 90 || rotation == 270 || rotation == -90 || rotation == -270
            VideoMeta(if (swap) rawH else rawW, if (swap) rawW else rawH, d)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
