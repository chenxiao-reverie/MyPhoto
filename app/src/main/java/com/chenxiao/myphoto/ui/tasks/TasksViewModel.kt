package com.chenxiao.myphoto.ui.tasks

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** P9 任务中心 VM（M6-T5）：任务列表 + 入队 + 重试 + 清空已完成 */
@HiltViewModel
class TasksViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val store: CompressTaskStore
) : ViewModel() {

    val tasks: StateFlow<List<CompressTask>> = store.tasks
    val current: StateFlow<CompressTask?> = store.current

    fun enqueueAndStart(items: List<CompressTask>) {
        if (items.isEmpty()) return
        store.enqueue(items)
        startWorker()
    }

    fun retry(id: Long) {
        store.retry(id)
        startWorker()
    }

    fun clearFinished() = store.clearFinished()

    private fun startWorker() {
        viewModelScope.launch {
            WorkManager.getInstance(context)
                .enqueue(OneTimeWorkRequestBuilder<com.chenxiao.myphoto.worker.CompressWorker>().build())
        }
    }
}
