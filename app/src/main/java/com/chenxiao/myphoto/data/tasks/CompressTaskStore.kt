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
 * 压缩任务队列持久化（SharedPreferences + kotlinx-serialization，零新依赖）。
 * 「串行队列」语义：Worker 一次取队列首个 QUEUED 处理；失败记录继续下一项。
 */
@Serializable
private data class TaskList(val tasks: List<CompressTask>)

@Singleton
class CompressTaskStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences("myphoto_compress_tasks", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _tasks = MutableStateFlow(read())
    val tasks: StateFlow<List<CompressTask>> = _tasks.asStateFlow()

    private val _current = MutableStateFlow<CompressTask?>(null)
    val current: StateFlow<CompressTask?> = _current.asStateFlow()

    fun enqueue(items: List<CompressTask>) {
        val existing = _tasks.value.map { it.id }.toSet()
        val seen = existing.toMutableSet()
        val added = items.filter { seen.add(it.id) } // 同批次内也去重
        update(_tasks.value + added)
    }

    fun nextQueued(): CompressTask? = _tasks.value.firstOrNull { it.status == CompressTask.STATUS_QUEUED }

    fun markRunning(id: Long) {
        update(_tasks.value.map { if (it.id == id) it.copy(status = CompressTask.STATUS_RUNNING) else it })
        _current.value = _tasks.value.firstOrNull { it.id == id }
    }

    fun markSuccess(id: Long, afterBytes: Long, removedSummary: List<String> = emptyList()) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(
                status = CompressTask.STATUS_SUCCESS,
                afterBytes = afterBytes,
                removedSummary = removedSummary
            ) else it
        })
        if (_current.value?.id == id) _current.value = null
    }

    fun markFailed(id: Long, error: String) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(status = CompressTask.STATUS_FAILED, error = error) else it
        })
        if (_current.value?.id == id) _current.value = null
    }

    fun retry(id: Long) {
        update(_tasks.value.map {
            if (it.id == id) it.copy(status = CompressTask.STATUS_QUEUED, error = null) else it
        })
    }

    fun clearFinished() {
        update(_tasks.value.filter { it.status == CompressTask.STATUS_QUEUED || it.status == CompressTask.STATUS_RUNNING })
    }

    fun summary(): TaskSummary {
        val list = _tasks.value
        return TaskSummary(
            total = list.size,
            done = list.count { it.status == CompressTask.STATUS_SUCCESS },
            failed = list.count { it.status == CompressTask.STATUS_FAILED },
            savedBytes = list.filter { it.status == CompressTask.STATUS_SUCCESS }.sumOf { it.savedBytes }
        )
    }

    private fun update(list: List<CompressTask>) {
        _tasks.value = list
        prefs.edit().putString(KEY_TASKS, json.encodeToString(TaskList(list))).apply()
    }

    private fun read(): List<CompressTask> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<TaskList>(raw).tasks }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY_TASKS = "compress_tasks_v1"
    }
}
