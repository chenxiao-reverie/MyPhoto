package com.chenxiao.myphoto.spike

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.exifinterface.media.ExifInterface
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.media.metadata.JpegSegmentRewriter
import com.chenxiao.myphoto.media.metadata.SanitizePipeline
import com.chenxiao.myphoto.media.metadata.SegmentInventory
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * M7 AC13 真机验证 spike（仅 debug）：adb 启动，实跑净化管线并写 logcat。
 *
 * 覆盖：
 *  1. 检测摘要（metadata-extractor 2.21.0 重读原文件）
 *  2. 白名单重建 + 段级裁剪（内存中，直接执行，绕过输出三态与回收站，避免测试过程污染回收站）
 *  3. 双重重读验证（SanitizeVerifier：metadata-extractor 目录级 + 字节级 + AndroidX 字段比对 + 像素逐字节）
 *  4. live 分支（verifyLiveJpeg：GCamera XMP 保留 + 尾部 MP4 逐字节一致）
 *  5. RAW/HEIC/视频 → 暂不支持分派
 *  6. 任务队列模式 sanitizeTask（SAVE_AS 落盘，供 adb 核对产物）
 *  7. 批量队列（batch）：真实 CompressTaskStore 入队 + WorkManager 调度真实 CompressWorker，
 *     轮询任务状态终态并按任务中心结果行口径打印（验证 M7-T4 串行队列端到端）
 *
 * 用法：
 *   adb shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity \
 *     --es input /sdcard/Pictures/dirty_m7.jpg --es mode full
 *   mode: detect | full | task | live | unsupported | batch
 *   batch 模式：input=逗号分隔的多文件路径（至少 2 个），--es category 默认 PHOTO
 */
@AndroidEntryPoint
class SanitizeSpikeActivity : ComponentActivity() {

    @Inject lateinit var pipeline: SanitizePipeline
    @Inject lateinit var taskStore: CompressTaskStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input")
        val mode = intent.getStringExtra("mode") ?: "full"
        if (input == null) {
            log("FAIL 缺 input 参数")
            finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (mode) {
                    "detect" -> runDetect(input)
                    "live" -> runLive(input)
                    "unsupported" -> runUnsupported(input)
                    "task" -> runTask(input, intent.getStringExtra("category") ?: "PHOTO")
                    "batch" -> runBatch(input.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                    else -> runFull(input)
                }
            } catch (e: Exception) {
                log("ERROR ${e.javaClass.simpleName}: ${e.message}")
                Log.e(TAG, "spike failed", e)
            }
            finish()
        }
    }

    /** 1. 检测摘要 */
    private fun runDetect(path: String) {
        val f = File(path)
        val inv = pipeline.detectSummary(f)
        log("DETECT format=${inv.format} pixelBytes=${inv.pixelBytes} hasGps=${inv.hasGps} " +
            "hasMakerNotes=${inv.hasMakerNotes} hasSoftware=${inv.hasSoftware} hasThumbnail=${inv.hasThumbnail}")
        inv.items.forEach { log("  ITEM ${it.kind} | ${it.label} | ${it.markerOrChunk} | ${it.length}B") }
        log("DETECT-OK")
    }

    /** 2+3. 全链路：白名单重建 + 段级裁剪 + 双重重读（内存中，不落盘） */
    private fun runFull(path: String) {
        val f = File(path)
        val ext = f.extension.lowercase()
        val dispatch = SanitizePipeline.dispatchOf(ext, "PHOTO")
        log("DISPATCH=$dispatch ext=$ext")
        if (dispatch == SanitizePipeline.Dispatch.UNSUPPORTED) {
            log("SKIP 不支持格式")
            return
        }
        val isLive = isLivePhoto(f)
        log("isLive=$isLive")
        val original = f.readBytes()

        // 白名单字段 + 内存净化（与 SanitizePipeline.sanitizeCore 相同的核心步骤）
        val fields = if (dispatch == SanitizePipeline.Dispatch.JPEG) {
            com.chenxiao.myphoto.media.metadata.ExifRebuilder.readFields(f)
        } else null
        fields?.let {
            log("FIELDS make=${it.make} model=${it.model} orientation=${it.orientation} " +
                "exposure=${it.exposureTime} fNumber=${it.fNumber} " +
                "focal=${it.focalLength} iso=${it.iso} lens=${it.lensModel} " +
                "subSec=${it.subSecTimeOriginal} pixelX=${it.pixelX} pixelY=${it.pixelY}")
        }
        val sanitized: ByteArray = when (dispatch) {
            SanitizePipeline.Dispatch.JPEG -> {
                val replacement = fields?.let {
                    com.chenxiao.myphoto.media.metadata.ExifRebuilder.rebuild(
                        it, com.chenxiao.myphoto.media.metadata.ExifRebuilder.RebuildOptions(
                            keepGps = false, keepThumbnail = false
                        )
                    )
                }
                JpegSegmentRewriter.rewrite(original, exifReplacement = replacement, keepLiveXmp = isLive).bytes
            }
            SanitizePipeline.Dispatch.PNG ->
                com.chenxiao.myphoto.media.metadata.PngChunkRewriter.rewrite(original).bytes
            SanitizePipeline.Dispatch.WEBP ->
                com.chenxiao.myphoto.media.metadata.WebpChunkRewriter.rewrite(original).bytes
            else -> error("unreachable")
        }
        log("SANITIZE-BYTES before=${original.size} after=${sanitized.size} saved=${original.size - sanitized.size}")

        // 落临时文件供双读验证（spike 专用，验证后删除）
        val tmp = File(cacheDir, "spike_sanitized.jpg")
        tmp.writeBytes(sanitized)
        val report = when {
            dispatch == SanitizePipeline.Dispatch.JPEG && isLive ->
                com.chenxiao.myphoto.media.metadata.SanitizeVerifier.verifyLiveJpeg(f, tmp, fields)
            dispatch == SanitizePipeline.Dispatch.JPEG ->
                com.chenxiao.myphoto.media.metadata.SanitizeVerifier.verifyJpeg(f, tmp, fields)
            dispatch == SanitizePipeline.Dispatch.PNG ->
                com.chenxiao.myphoto.media.metadata.SanitizeVerifier.verifyPng(f, tmp)
            else -> com.chenxiao.myphoto.media.metadata.SanitizeVerifier.verifyWebp(f, tmp)
        }
        if (report.ok) {
            log("VERIFY-OK 双重重读全部通过（metadata-extractor + AndroidX + 像素逐字节）")
        } else {
            report.failures.forEach { log("  VERIFY-FAIL: $it") }
        }

        // 预览移除清单（与弹窗摘要卡同口径）
        val inv = SegmentInventory.detect(f)
        val removed = SanitizePipeline.previewRemovals(inv, dispatch, fields)
        log("REMOVED=${removed.joinToString("、")}")

        // 独立第三方复核：metadata-extractor 读产物（目录名清单）+ AndroidX 读关键字段
        val mde = try {
            com.drew.imaging.jpeg.JpegMetadataReader.readMetadata(tmp).directories.map { it.name }
        } catch (_: Exception) { emptyList() }
        log("MDE-DIRS(${mde.size})=${mde.sorted()}")
        if (dispatch == SanitizePipeline.Dispatch.JPEG) {
            val ex = ExifInterface(tmp.absolutePath)
            log("AX-READ make=${ex.getAttribute(ExifInterface.TAG_MAKE)} " +
                "model=${ex.getAttribute(ExifInterface.TAG_MODEL)} " +
                "orientation=${ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)} " +
                "software=${ex.getAttribute(ExifInterface.TAG_SOFTWARE)} " +
                "gps=${ex.latLong} hasThumbnail=${ex.hasThumbnail()}")
        }
        tmp.delete()
        log("FULL-OK")
    }

    /** 4. live 分支专项（保留 GCamera XMP + 尾部 MP4 逐字节一致；EXIF 走白名单重建，与生产路径一致） */
    private fun runLive(path: String) {
        val f = File(path)
        val original = f.readBytes()
        val fields = com.chenxiao.myphoto.media.metadata.ExifRebuilder.readFields(f)
        val replacement = fields?.let {
            com.chenxiao.myphoto.media.metadata.ExifRebuilder.rebuild(
                it, com.chenxiao.myphoto.media.metadata.ExifRebuilder.RebuildOptions(
                    keepGps = false, keepThumbnail = false
                )
            )
        }
        val out = JpegSegmentRewriter.rewrite(original, exifReplacement = replacement, keepLiveXmp = true).bytes
        val tmp = File(cacheDir, "spike_live.jpg")
        tmp.writeBytes(out)
        val report = com.chenxiao.myphoto.media.metadata.SanitizeVerifier.verifyLiveJpeg(f, tmp, fields)
        if (report.ok) log("LIVE-VERIFY-OK 尾部 MP4 逐字节一致 + GCamera XMP 保留 + 白名单字段保留")
        else report.failures.forEach { log("  LIVE-VERIFY-FAIL: $it") }
        tmp.delete()
        log("LIVE-DONE")
    }

    /** 5. 暂不支持分派（RAW/视频） */
    private fun runUnsupported(path: String) {
        val f = File(path)
        val category = when (f.extension.lowercase()) {
            "dng", "arw", "raw", "cr2", "nef" -> "RAW"
            "mp4", "mov", "mkv", "3gp" -> "VIDEO"
            else -> "PHOTO"
        }
        val dispatch = SanitizePipeline.dispatchOf(f.extension.lowercase(), category)
        log("UNSUPPORTED dispatch=$dispatch category=$category ext=${f.extension}")
        log("UNSUPPORTED-DONE")
    }

    /** 6. 任务队列模式（sanitizeTask + SAVE_AS 落盘，产物供 adb pull 核对）。
     *  extra: category（默认 PHOTO；live 图传 LIVE_PHOTO 走 live 分支落盘） */
    private suspend fun runTask(path: String, category: String) {
        val f = File(path)
        val result = pipeline.sanitizeTask(
            mediaItemId = 0L,
            sourcePath = f.absolutePath,
            ext = f.extension.lowercase(),
            category = category,
            options = SanitizePipeline.Options(keepGps = false, keepThumbnail = false),
            requestedMode = CompressOutputMode.SAVE_AS
        )
        log("TASK success=${result.success} before=${result.beforeBytes} after=${result.afterBytes} " +
            "saved=${result.savedBytes} removed=${result.removedSummary.joinToString("、")} " +
            "out=${result.outputPath} err=${result.error}")
        // live 产物：MotionPhotoParser 解析断言（动态段可播放的解析层证据）。
        // 口径：动态段长度一致 + 距文件尾距离一致（绝对 offset 随头部净化缩减等量前移，属预期）+ format 保留。
        if (category == "LIVE_PHOTO" && result.success && result.outputPath != null) {
            val info = com.chenxiao.myphoto.media.live.MotionPhotoParser.parse(File(result.outputPath))
            val origInfo = com.chenxiao.myphoto.media.live.MotionPhotoParser.parse(f)
            log("LIVE-TASK parse=${info != null} origOffset=${origInfo?.offset} newOffset=${info?.offset} " +
                "origLen=${origInfo?.length} newLen=${info?.length} format=${info?.format}")
            if (info != null && origInfo != null) {
                val newTailDist = File(result.outputPath!!).length() - info.offset
                val origTailDist = f.length() - origInfo.offset
                val sameVideo = info.length == origInfo.length && newTailDist == origTailDist &&
                    info.format == origInfo.format
                log(if (sameVideo) "LIVE-TASK-OK 动态段长度/尾距/格式一致（可播放）"
                else "LIVE-TASK-FAIL 动态段不一致 len=${info.length}/${origInfo.length} " +
                    "tailDist=$newTailDist/$origTailDist fmt=${info.format}/${origInfo.format}")
            }
        }
        log("TASK-DONE")
    }

    /**
     * 7. 批量队列端到端（M7-T4）：构造 CompressTask(type=SANITIZE) 入队 CompressTaskStore →
     * WorkManager 调度真实 CompressWorker（Hilt 注入）串行消费 → 轮询状态流至全部终态 →
     * 按任务中心结果行口径打印（「已移除…（−X KB）」语义的原始数据）。
     * 覆盖：串行顺序、失败记录继续、不支持格式不入队、结果行数据完整性。
     */
    private suspend fun runBatch(paths: List<String>) {
        if (paths.size < 2) {
            log("BATCH-FAIL 需要至少 2 个文件（--es input path1,path2,...）")
            return
        }
        val now = System.currentTimeMillis()
        val tasks = ArrayList<CompressTask>()
        var skipped = 0
        paths.forEachIndexed { i, path ->
            val f = File(path)
            if (!f.exists()) {
                log("  SKIP 不存在的文件: $path")
                skipped++
                return@forEachIndexed
            }
            val ext = f.extension.lowercase()
            val category = when (ext) {
                "dng", "arw" -> "RAW"
                else -> "PHOTO"
            }
            if (SanitizePipeline.dispatchOf(ext, category) == SanitizePipeline.Dispatch.UNSUPPORTED) {
                log("  SKIP 不支持格式（不入队）: $path")
                skipped++
                return@forEachIndexed
            }
            tasks += CompressTask(
                id = now + i + 1,
                sourcePath = f.absolutePath,
                fileName = f.name,
                mediaItemId = 0L,   // spike 环境无 DB 媒体行（覆盖模式 size 同步跳过，与 mediaItemId=0 分支一致）
                category = category,
                type = CompressTask.TYPE_SANITIZE,
                status = CompressTask.STATUS_QUEUED,
                beforeBytes = f.length(),
                outputMode = CompressOutputMode.SAVE_AS.store,
                keepGps = false,
                keepThumbnail = false,
                templateName = "元数据净化",
                createdAt = now
            )
        }
        if (tasks.isEmpty()) {
            log("BATCH-FAIL 无可入队任务")
            return
        }
        log("BATCH-ENQUEUE count=${tasks.size} skipped=$skipped")
        taskStore.enqueue(tasks)
        WorkManager.getInstance(applicationContext).enqueue(
            OneTimeWorkRequestBuilder<com.chenxiao.myphoto.worker.CompressWorker>().build()
        )
        // 轮询至本批全部终态（Worker 串行消费，上限 5 分钟）
        val ids = tasks.map { it.id }.toSet()
        val deadline = System.currentTimeMillis() + 5 * 60_000
        while (System.currentTimeMillis() < deadline) {
            val states = taskStore.tasks.value.filter { it.id in ids }
            if (states.isNotEmpty() && states.all {
                    it.status == CompressTask.STATUS_SUCCESS || it.status == CompressTask.STATUS_FAILED
                }) {
                break
            }
            delay(300)
        }
        // 结果行（与任务中心 TasksScreen 同口径数据）
        val results = taskStore.tasks.value.filter { it.id in ids }.sortedBy { it.createdAt }
        var success = 0
        results.forEach { t ->
            log("  RESULT [${t.status}] ${t.fileName} before=${t.beforeBytes} after=${t.afterBytes} " +
                "saved=${t.savedBytes} removed=${t.removedSummary.joinToString("、")} err=${t.error}")
            if (t.status == CompressTask.STATUS_SUCCESS) success++
        }
        val summary = taskStore.summary()
        log("BATCH-DONE success=$success/${results.size} queueSummary(total=${summary.total} done=${summary.done} failed=${summary.failed})")
        log(if (success == results.size) "BATCH-OK 全部成功" else "BATCH-PARTIAL 部分失败（见 RESULT 行）")
    }

    /** live 判定（与 MotionPhotoParser 四级识别一致：头部 64KB 找 GCamera 标记） */
    private fun isLivePhoto(f: File): Boolean {
        val head = java.io.RandomAccessFile(f, "r").use { raf ->
            val n = minOf(64 * 1024, f.length().toInt())
            ByteArray(n).also { raf.readFully(it, 0, n) }
        }
        val text = String(head, Charsets.ISO_8859_1)
        return "GCamera:" in text
    }

    private fun log(msg: String) = Log.i(TAG, msg)

    companion object {
        private const val TAG = "SanitizeSpike"
    }
}
