package com.chenxiao.myphoto.spike

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.tasks.SanitizeTask
import com.chenxiao.myphoto.data.tasks.SanitizeTaskStore
import com.chenxiao.myphoto.worker.SanitizeWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * M7-T4 队列验收 spike（v1.5 起仅服务净化）：入队两个任务（一个有效 + 一个故意失败），
 * 观察串行与失败继续。
 *
 * 用法：
 *   adb shell am start -n com.chenxiao.myphoto/.spike.QueueSpikeActivity \
 *     --es input /sdcard/Pictures/dirty_m7.jpg
 */
@AndroidEntryPoint
class QueueSpikeActivity : ComponentActivity() {
    @Inject lateinit var store: SanitizeTaskStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input") ?: run { log("FAIL 缺 input"); finish(); return }
        store.clearFinished() // 清掉上一轮 spike 残留，避免干扰判定
        val now = System.currentTimeMillis()
        store.enqueue(
            listOf(
                SanitizeTask(id = now, sourcePath = input, fileName = "valid.jpg",
                    category = "PHOTO",
                    status = SanitizeTask.STATUS_QUEUED, beforeBytes = 1_000_000, outputMode = "SAVE_AS"),
                SanitizeTask(id = now + 1, sourcePath = "/sdcard/not_exist.jpg", fileName = "bad.jpg",
                    category = "PHOTO",
                    status = SanitizeTask.STATUS_QUEUED, beforeBytes = 0, outputMode = "SAVE_AS")
            )
        )
        WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<SanitizeWorker>().build())
        CoroutineScope(Dispatchers.IO).launch {
            repeat(30) {
                delay(1000)
                val s = store.summary()
                val list = store.tasks.value.map { task ->
                    "${task.fileName}:${task.status}${task.error?.let { e -> "($e)" } ?: ""}"
                }
                log("PROGRESS total=${s.total} done=${s.done} failed=${s.failed} [$list]")
                if (s.done + s.failed >= 2) { log("DONE"); finish(); return@launch }
            }
            log("TIMEOUT")
            finish()
        }
    }
    private fun log(msg: String) = Log.i("QueueSpike", msg)
}
