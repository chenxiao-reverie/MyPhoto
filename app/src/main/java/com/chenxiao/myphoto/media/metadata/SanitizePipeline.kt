package com.chenxiao.myphoto.media.metadata

import com.chenxiao.myphoto.data.compress.CompressOutputPolicy
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.media.live.MotionPhotoParser
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SanitizePipeline（方案书 §16.9，M7-T3）：元数据净化执行管线。
 *
 * 流程：格式分派（JPEG/PNG/WebP；RAW/HEIC/视频 → 暂不支持）→ live 分支判定 →
 * EXIF 白名单重建（[ExifRebuilder]）→ 段级裁剪（[JpegSegmentRewriter] / [PngChunkRewriter] / [WebpChunkRewriter]）→
 * 双重重读验证（[SanitizeVerifier]，失败保原文件）→ 三态落盘（复用 [CompressOutputPolicy]，覆盖原图进回收站可逆）。
 *
 * 纯字节操作、零重编码；任何一步失败 → 返回失败结果，调用方不输出半净产物（方案书 §16.9 Verifier 语义）。
 */
@Singleton
class SanitizePipeline @Inject constructor(
    private val outputPolicy: CompressOutputPolicy
) {

    /** 净化配置（GPS/缩略图开关，方案书 §16.9「开关持久化」） */
    data class Options(
        val keepGps: Boolean = false,
        val keepThumbnail: Boolean = false
    )

    /** 净化结果（任务中心结果行与 Snackbar 反馈共用） */
    data class Result(
        val success: Boolean,
        val beforeBytes: Long,
        val afterBytes: Long,
        /** 已移除的段/字段清单（摘要，如 "XMP、IPTC、MakerNotes、缩略图"） */
        val removedSummary: List<String>,
        /** 最终落盘路径（覆盖模式 = 原路径；另存模式 = 副本路径） */
        val outputPath: String?,
        val error: String? = null
    ) {
        val savedBytes: Long get() = (beforeBytes - afterBytes).coerceAtLeast(0)
    }

    /** 格式分派：JPEG/PNG/WebP 可净化；RAW/HEIC/视频/其他 → 暂不支持（方案书 §16.9 范围排除） */
    enum class Dispatch { JPEG, PNG, WEBP, UNSUPPORTED }

    fun dispatchOf(item: MediaItem): Dispatch = dispatchOf(item.ext, item.category)

    /**
     * 检测摘要（弹窗「检测摘要卡」数据源，方案书 §16.9：发现哪些段 XMP/IPTC/C2PA/GPS/缩略图/MakerNotes）。
     * 读取用 [SegmentInventory]（基于 metadata-extractor 2.21.0，任务书 §5 白名单依赖）。
     */
    fun detectSummary(file: File): SegmentInventory.Inventory = SegmentInventory.detect(file)

    companion object {
        /** 格式分派（纯函数，便于单测与任务队列侧复用） */
        fun dispatchOf(ext: String, category: String): Dispatch {
            if (category == Categories.RAW || category == Categories.VIDEO) return Dispatch.UNSUPPORTED
            return when (ext.lowercase()) {
                "jpg", "jpeg" -> Dispatch.JPEG
                "png" -> Dispatch.PNG
                "webp" -> Dispatch.WEBP
                else -> Dispatch.UNSUPPORTED   // HEIC/GIF/ARW/DNG 等
            }
        }

        /**
         * 预判移除清单（检测阶段 → 弹窗摘要卡「发现可移除」预览；净化完成后 → [Result.removedSummary]）。
         * 同一份口径，避免弹窗预览与实际结果不一致。
         */
        fun previewRemovals(
            inventory: SegmentInventory.Inventory,
            dispatch: Dispatch,
            fields: ExifRebuilder.ExifFields?
        ): List<String> = buildRemovedSummary(inventory, dispatch, fields)

        /**
         * 已移除清单生成：从原文件检测摘要中筛出「会被去除的项」。
         * 白名单字段重建会丢掉的非白名单字段（Software/Artist 等）+ 非白名单段（XMP/IPTC/C2PA/COM/…）。
         */
        private fun buildRemovedSummary(
            inventory: SegmentInventory.Inventory,
            dispatch: Dispatch,
            fields: ExifRebuilder.ExifFields?
        ): List<String> {
            val out = ArrayList<String>()
            // 段级去除项
            val dropped = inventory.items.mapNotNull { item ->
                when (item.kind) {
                    SegmentInventory.Kind.XMP -> "XMP"
                    SegmentInventory.Kind.IPTC -> "IPTC"
                    SegmentInventory.Kind.C2PA -> "C2PA"
                    SegmentInventory.Kind.COM -> "注释"
                    SegmentInventory.Kind.SOFTWARE -> "Software"
                    SegmentInventory.Kind.EXIF -> {
                        // JPEG 的 EXIF APP1 是白名单重建保留（不进移除清单）；PNG/WebP 的 eXIf/EXIF chunk 整体去除
                        if (dispatch == Dispatch.JPEG) null else "EXIF"
                    }
                    SegmentInventory.Kind.OTHER -> {
                        // 保留段（ICC/APP0-JFIF）不算「移除」
                        if (item.markerOrChunk == "APP2" || item.markerOrChunk == "APP0") null
                        // PNG iCCP / WebP ICCP = 内嵌 ICC 色彩配置，与 JPEG APP2(ICC) 同口径保留
                        else if (item.markerOrChunk == "ICCP" || item.markerOrChunk == "iCCP") null
                        // GCamera live 标记：rewriter 按 live 分支保留（含 GCamera: 的混合 APP1），不算移除
                        else if (item.label == "GCamera live 标记") null
                        else if (item.label.startsWith("文本元数据")) "文本元数据"
                        else if (dispatch == Dispatch.WEBP) null   // WebP OTHER 保留项不进摘要
                        // 其余 OTHER（APP3..APP15、APP1(其他)、APP14 Adobe 等）= rewriter 去除段，计入移除清单
                        else item.label
                    }
                    else -> null
                }
            }
            out += dropped.distinct()
            // EXIF 内非白名单字段
            if (dispatch == Dispatch.JPEG) {
                if (inventory.hasMakerNotes) out += "MakerNotes"
                if (inventory.hasSoftware) out += "Software"
                if (inventory.hasThumbnail) out += "缩略图"
                if (inventory.hasGps) out += "GPS 定位"
            }
            return out.distinct()
        }
    }

    /**
     * 执行净化。
     * @param item 媒体行（path/ext/category/mediaItemId）
     * @param options GPS/缩略图开关
     * @param requestedMode 请求的输出方式（null = 用设置默认；ASK 兜底 SAVE_AS，绝不静默覆盖原图）
     * @return 结果。验证失败 → success=false、原文件不动。
     */
    suspend fun sanitize(
        item: MediaItem,
        options: Options = Options(),
        requestedMode: CompressOutputMode? = null
    ): Result {
        val source = File(item.path)
        val beforeBytes = source.length()
        val dispatch = dispatchOf(item)
        if (dispatch == Dispatch.UNSUPPORTED) {
            return Result(
                false, beforeBytes, beforeBytes, emptyList(), null,
                when {
                    item.category == Categories.RAW -> "RAW 文件不参与净化（重编码会毁数据）"
                    item.category == Categories.VIDEO -> "视频文件不参与净化"
                    else -> "暂不支持的格式（${item.ext.uppercase()}），一期仅支持 JPEG/PNG/WebP"
                }
            )
        }

        // live 分支判定（GCamera XMP 保留 + 尾部 MP4 原样）
        val isLive = item.category == Categories.LIVE_PHOTO ||
            (item.isLive && dispatch == Dispatch.JPEG)
        return sanitizeCore(item.id, source, item.ext, item.category, isLive, dispatch, beforeBytes, options, requestedMode)
    }

    /**
     * 任务队列侧入口（M7-T4）：Worker 只持有任务字段（无完整 MediaItem），
     * 构造轻量行复用同一净化逻辑。
     */
    suspend fun sanitizeTask(
        mediaItemId: Long,
        sourcePath: String,
        ext: String,
        category: String,
        options: Options = Options(),
        requestedMode: CompressOutputMode? = null
    ): Result {
        val source = File(sourcePath)
        val beforeBytes = source.length()
        val dispatch = dispatchOf(ext, category)
        if (dispatch == Dispatch.UNSUPPORTED) {
            return Result(
                false, beforeBytes, beforeBytes, emptyList(), null,
                when {
                    category == Categories.RAW -> "RAW 文件不参与净化（重编码会毁数据）"
                    category == Categories.VIDEO -> "视频文件不参与净化"
                    else -> "暂不支持的格式（${ext.uppercase()}），一期仅支持 JPEG/PNG/WebP"
                }
            )
        }
        val isLive = category == Categories.LIVE_PHOTO
        return sanitizeCore(mediaItemId, source, ext, category, isLive, dispatch, beforeBytes, options, requestedMode)
    }

    private suspend fun sanitizeCore(
        mediaItemId: Long,
        source: File,
        ext: String,
        category: String,
        isLive: Boolean,
        dispatch: Dispatch,
        beforeBytes: Long,
        options: Options,
        requestedMode: CompressOutputMode?
    ): Result {

        // 1. 读白名单字段 + 检测摘要
        val fields = if (dispatch == Dispatch.JPEG) ExifRebuilder.readFields(source) else null

        // 2. 净化字节（在内存完成，不落临时文件——验证失败即丢弃）
        val sanitizedBytes: ByteArray = try {
            when (dispatch) {
                Dispatch.JPEG -> {
                    val exifReplacement = if (fields != null) {
                        ExifRebuilder.rebuild(fields, ExifRebuilder.RebuildOptions(
                            keepGps = options.keepGps, keepThumbnail = options.keepThumbnail
                        ))
                    } else null
                    JpegSegmentRewriter.rewrite(
                        source.readBytes(),
                        exifReplacement = exifReplacement,
                        keepLiveXmp = isLive
                    ).bytes
                }
                Dispatch.PNG -> PngChunkRewriter.rewrite(source.readBytes()).bytes
                Dispatch.WEBP -> WebpChunkRewriter.rewrite(source.readBytes()).bytes
                Dispatch.UNSUPPORTED -> error("unreachable")
            }
        } catch (e: Exception) {
            return Result(false, beforeBytes, beforeBytes, emptyList(), null,
                "净化失败：${e.message ?: e.javaClass.simpleName}")
        }

        // 3. 双重重读验证（AC13 核心）：失败 → 保原文件
        val tempFile = writeTempForVerify(source, sanitizedBytes)
        val report = try {
            when (dispatch) {
                Dispatch.JPEG -> if (isLive) {
                    SanitizeVerifier.verifyLiveJpeg(source, tempFile, fields)
                } else {
                    SanitizeVerifier.verifyJpeg(
                        source, tempFile, fields,
                        keepLiveXmp = isLive,
                        expectGps = options.keepGps,
                        expectThumbnail = options.keepThumbnail
                    )
                }
                Dispatch.PNG -> SanitizeVerifier.verifyPng(source, tempFile)
                Dispatch.WEBP -> SanitizeVerifier.verifyWebp(source, tempFile)
                Dispatch.UNSUPPORTED -> error("unreachable")
            }
        } finally {
            tempFile.delete()
        }
        if (!report.ok) {
            return Result(false, beforeBytes, beforeBytes, emptyList(), null,
                "验证未通过，已保留原文件：${report.firstFailure()}")
        }

        // 4. 已移除清单（检测摘要 → 摘要卡与任务中心结果行共用）
        val removed = previewRemovals(SegmentInventory.detect(source), dispatch, fields)

        // 5. 三态落盘（复用压缩输出策略：覆盖模式原图进回收站可逆）
        val plan = outputPolicy.planFor(source.path, requestedMode)
        if (plan.trashOriginal) {
            val moved = outputPolicy.prepareOverwrite(mediaItemId)
            if (moved.failed > 0) {
                return Result(false, beforeBytes, beforeBytes, removed, null,
                    "原图移入回收站失败：${moved.error}")
            }
        }
        val final = File(plan.finalPath)
        try {
            final.parentFile?.mkdirs()
            if (final.exists()) final.delete()
            final.writeBytes(sanitizedBytes)
        } catch (e: Exception) {
            return Result(false, beforeBytes, beforeBytes, removed, null,
                "落盘失败：${e.message ?: e.javaClass.simpleName}")
        }

        return Result(true, beforeBytes, final.length(), removed, final.path)
    }

    /** 验证用临时文件（应用内部 cache，验证后即删；避免污染用户目录） */
    private fun writeTempForVerify(source: File, bytes: ByteArray): File {
        val dir = File(source.parentFile ?: File("."), ".myphoto_sanitize_tmp")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, ".verify_${System.currentTimeMillis()}.${source.extension}")
        f.writeBytes(bytes)
        return f
    }
}
