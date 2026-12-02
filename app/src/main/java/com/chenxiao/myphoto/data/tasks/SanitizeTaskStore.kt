package com.chenxiao.myphoto.data.tasks

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 净化任务队列持久化（SharedPreferences + kotlinx-serialization，零新依赖）。
 * 「串行队列」语义：Worker 一次取队列首个 QUEUED 处理；失败记录原因后继续下一项。
 *
 * 原 CompressTaskStore（M6-T5 压缩队列）随压缩功能整体移除后改名净化专用。
 * 存量兼容（v1.5 用户裁决）：
 * - prefs 文件名沿用 myphoto_compress_tasks（存量队列 JSON 不丢、不迁移）；
 * - 历史残留 COMPRESS 任务读取时按 type 字段过滤丢弃（仅保留 SANITIZE 行）；
 * - JSON key compress_tasks_v1 不变。
 */
@Serializable
private data class TaskList(val tasks: List<SanitizeTask>)

@Singleton
class SanitizeTaskStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences("myphoto_compress_tasks", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _tasks = MutableStateFlow(read())
    val tasks: StateFlow<List<SanitizeTask>> = _tasks.asStateFlow()

    private val _current = MutableStateFlow<SanitizeTask?>(null)
    val current: StateFlow<SanitizeTask?> = _current.asStateFlow()

    fun enqueue(items: List<SanitizeTask>) {
        val existing = _tasks.value.map { it.id }.toSet()
        val seen = existing.toMutableSet()
        val added = items.filter { seen.add(it.id) } // 同批次内也去重
        update(_tasks.value + added)
    }

    fun nextQueued(): SanitizeTask? = _tasks.value.firstOrNull { it.status == SanitizeTask.STATUS_QUEUED }

    fun markRunning(id: Long) {
        update(_tasks.value.map { if (it.id == id) it.copy(status = SanitizeTask.STATUS_RUNNING) else it })
        _current.value = _tasks.value.firstOrNull { it.id == id }
    }

    fun markSuccess(id: Long, afterBytes: Long, removedSummary: List<String> = emptyList()) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(
                status = SanitizeTask.STATUS_SUCCESS,
                afterBytes = afterBytes,
                removedSummary = removedSummary
            ) else it
        })
        if (_current.value?.id == id) _current.value = null
    }

    fun markFailed(id: Long, error: String) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(status = SanitizeTask.STATUS_FAILED, error = error) else it
        })
        if (_current.value?.id == id) _current.value = null
    }

    fun retry(id: Long) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(status = SanitizeTask.STATUS_QUEUED, error = null) else it
        })
    }

    fun clearFinished() {
        update(_tasks.value.filter { it.status == SanitizeTask.STATUS_QUEUED || it.status == SanitizeTask.STATUS_RUNNING })
    }

    fun summary(): TaskSummary {
        val list = _tasks.value
        return TaskSummary(
            total = list.size,
            done = list.count { it.status == SanitizeTask.STATUS_SUCCESS },
            failed = list.count { it.status == SanitizeTask.STATUS_FAILED },
            savedBytes = list.filter { it.status == SanitizeTask.STATUS_SUCCESS }.sumOf { it.savedBytes }
        )
    }

    private fun update(list: List<SanitizeTask>) {
        _tasks.value = list
        prefs.edit().putString(KEY_TASKS, json.encodeToString(TaskList(list))).apply()
    }

    private fun read(): List<SanitizeTask> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<TaskList>(raw).tasks }
            .getOrDefault(emptyList())
            // v1.5：压缩功能整体移除——历史残留 COMPRESS 任务（type 字段缺失或非 SANITIZE）读取时过滤丢弃
            .filter { it.type == SanitizeTask.TYPE_SANITIZE }
    }

    private companion object {
        const val KEY_TASKS = "compress_tasks_v1"
    }
}
