package com.chenxiao.myphoto.spike

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.worker.CompressWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** M6-T4/T5 验收 spike：入队两个任务（一个有效 + 一个故意失败），观察串行与失败继续。 */
@AndroidEntryPoint
class QueueSpikeActivity : ComponentActivity() {
    @Inject lateinit var store: CompressTaskStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input") ?: run { log("FAIL 缺 input"); finish(); return }
        store.clearFinished() // 清掉上一轮 spike 残留，避免干扰判定
        val now = System.currentTimeMillis()
        store.enqueue(
            listOf(
                CompressTask(id = now, sourcePath = input, fileName = "valid.mp4",
                    category = "VIDEO", templateId = 2, templateName = "抖音",
                    status = CompressTask.STATUS_QUEUED, beforeBytes = 3465274, outputMode = "SAVE_AS"),
                CompressTask(id = now + 1, sourcePath = "/sdcard/not_exist.mp4", fileName = "bad.mp4",
                    category = "VIDEO", templateId = 2, templateName = "抖音",
                    status = CompressTask.STATUS_QUEUED, beforeBytes = 0, outputMode = "SAVE_AS")
            )
        )
        WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<CompressWorker>().build())
        CoroutineScope(Dispatchers.IO).launch {
            repeat(30) {
                delay(1000)
                val s = store.summary()
                val list = store.tasks.value.map { task ->
                    var detail = ""
                    if (task.status == com.chenxiao.myphoto.data.tasks.CompressTask.STATUS_SUCCESS &&
                        task.fileName == "valid.mp4") {
                        val r = android.media.MediaMetadataRetriever()
                        try {
                            r.setDataSource("/sdcard/Pictures/MyPhotoM6/queue_in_compressed.mp4")
                            detail = "[${r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)}x" +
                                "${r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)}]"
                        } catch (_: Exception) {} finally { r.release() }
                    }
                    "${task.fileName}:${task.status}${detail}${task.error?.let { e -> "($e)" } ?: ""}"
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
