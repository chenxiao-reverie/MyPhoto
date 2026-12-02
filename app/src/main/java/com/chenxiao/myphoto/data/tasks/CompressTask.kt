package com.chenxiao.myphoto.data.tasks

import kotlinx.serialization.Serializable

/**
 * 压缩任务记录（M6-T5 任务中心 P9）。
 * 任务队列不进 Room（方案书 §15 一次建齐，不增表），落 SharedPreferences JSON；
 * M7 净化复用同一队列，type 字段预留 SANITIZE。
 */
@Serializable
data class CompressTask(
    val id: Long,
    val sourcePath: String,
    val fileName: String,
    val mediaItemId: Long = 0,                 // Room id（覆盖模式原图进回收站需要）
    val category: String = "",                 // MediaItem.category（图片/视频分派）
    val type: String = TYPE_COMPRESS,         // COMPRESS | SANITIZE（M7 净化复用同一队列）
    val templateName: String = "",
    val templateId: Long = 0,                  // compress_templates.id
    val status: String = STATUS_QUEUED,       // QUEUED | RUNNING | SUCCESS | FAILED
    val beforeBytes: Long = 0,
    val afterBytes: Long = 0,
    val error: String? = null,
    val outputMode: String = "",
    /** SANITIZE 专用：已移除元数据摘要（如 "XMP、IPTC、MakerNotes、GPS 定位"），任务中心结果行展示 */
    val removedSummary: List<String> = emptyList(),
    /** SANITIZE 专用：GPS/缩略图开关（null = 执行时用设置默认）。详情页单张走交互式弹窗不入队，仅批量入队携带 */
    val keepGps: Boolean? = null,
    val keepThumbnail: Boolean? = null,
    val createdAt: Long = 0
) {
    val savedBytes: Long get() = (beforeBytes - afterBytes).coerceAtLeast(0)

    companion object {
        const val TYPE_COMPRESS = "COMPRESS"
        const val TYPE_SANITIZE = "SANITIZE"
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_SUCCESS = "SUCCESS"
        const val STATUS_FAILED = "FAILED"
    }
}

/** 汇总行（P9 顶部「本次共 N 项 · 节省 X」） */
data class TaskSummary(val total: Int, val done: Int, val failed: Int, val savedBytes: Long)
