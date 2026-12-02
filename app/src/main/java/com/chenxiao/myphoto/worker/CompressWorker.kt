package com.chenxiao.myphoto.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.chenxiao.myphoto.data.repository.TemplateRepository
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.media.compress.CompressExecutor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 压缩队列 Worker（M6-T4，方案书 §16.8）：串行消费 CompressTaskStore 的 QUEUED 项，
 * 前台通知进度；单项失败记录原因后继续下一项；M7 净化复用同一队列（TYPE_SANITIZE）。
 */
@HiltWorker
class CompressWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val taskStore: CompressTaskStore,
    private val executor: CompressExecutor,
    private val templateRepository: TemplateRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching { setForeground(createForegroundInfo()) }
        var processed = 0
        while (true) {
            val task = taskStore.nextQueued() ?: break
            taskStore.markRunning(task.id)
            val result = runCatching {
                val template = templateRepository.getCompressTemplate(task.templateId)
                    ?: error("压缩模板不存在（id=${task.templateId}）")
                executor.execute(
                    sourcePath = task.sourcePath,
                    category = task.category,
                    mediaItemId = task.mediaItemId,
                    template = template,
                    requestedMode = CompressOutputMode.entries.firstOrNull { it.store == task.outputMode }
                )
            }.getOrElse { com.chenxiao.myphoto.media.compress.CompressExecutor.Result(
                false, 0, 0, it.message ?: "未知错误"
            ) }

            if (result.success) {
                taskStore.markSuccess(task.id, result.afterBytes)
            } else {
                taskStore.markFailed(task.id, result.error ?: "压缩失败")
            }
            processed++
            setProgress(workDataOf(KEY_PROCESSED to processed))
        }
        Result.success(workDataOf(KEY_PROCESSED to processed))
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "压缩队列", NotificationManager.IMPORTANCE_LOW)
        )
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("MyPhoto 正在压缩")
            .setContentText("后台串行处理中，可继续使用相册")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIF_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "compress"
        const val NOTIF_ID = 1003
        const val KEY_PROCESSED = "processed"
    }
}
