package com.chenxiao.myphoto.data.tasks

import kotlinx.serialization.Serializable

/**
 * 净化任务记录（M7-T4 批量队列；原 CompressTask 随压缩功能整体移除后改名净化专用）。
 * 任务队列不进 Room（方案书 §15 一次建齐，不增表），落 SharedPreferences JSON。
 *
 * v1.5（2026-12-02 用户裁决）：压缩功能整体移除 → 任务类型仅 SANITIZE 一种，
 * TYPE_COMPRESS / templateId / templateName 字段删除；存量队列 JSON 残留 COMPRESS 任务
 * 由 SanitizeTaskStore 读取时过滤丢弃（type 字段不再存在，legacy COMPRESS 记录无 type=SANITIZE 标记）。
 *
 * 存量兼容：prefs 文件名沿用 myphoto_compress_tasks，JSON key 沿用 tasks 结构。
 */
@Serializable
data class SanitizeTask(
    val id: Long,
    val sourcePath: String,
    val fileName: String,
    val mediaItemId: Long = 0,                 // Room id（覆盖模式原图进回收站需要）
    val category: String = "",                 // MediaItem.category（净化分派用）
    val type: String = TYPE_SANITIZE,         // 净化队列唯一类型（历史 COMPRESS 记录读取时过滤）
    val status: String = STATUS_QUEUED,       // QUEUED | RUNNING | SUCCESS | FAILED
    val beforeBytes: Long = 0,
    val afterBytes: Long = 0,
    val error: String? = null,
    val outputMode: String = "",
    /** 已移除元数据摘要（如 "XMP、IPTC、MakerNotes、缩略图"），任务中心结果行展示 */
    val removedSummary: List<String> = emptyList(),
    /** GPS/缩略图开关（null = 执行时用设置默认）。详情页单张走交互式弹窗不入队，仅批量入队携带 */
    val keepGps: Boolean? = null,
    val keepThumbnail: Boolean? = null,
    val createdAt: Long = 0
) {
    val savedBytes: Long get() = (beforeBytes - afterBytes).coerceAtLeast(0)

    companion object {
        const val TYPE_SANITIZE = "SANITIZE"
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_SUCCESS = "SUCCESS"
        const val STATUS_FAILED = "FAILED"
    }
}

/** 汇总行（P9 顶部「本次共 N 项」） */
data class TaskSummary(val total: Int, val done: Int, val failed: Int, val savedBytes: Long)
