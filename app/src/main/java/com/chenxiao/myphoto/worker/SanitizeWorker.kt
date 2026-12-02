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
import com.chenxiao.myphoto.data.repository.MediaRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SanitizeOutputMode
import com.chenxiao.myphoto.data.tasks.SanitizeTask
import com.chenxiao.myphoto.data.tasks.SanitizeTaskStore
import com.chenxiao.myphoto.media.metadata.SanitizePipeline
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 净化队列 Worker（原 CompressWorker，方案书 v1.4 §16.8 重定义）：
 * 压缩功能整体移除后，串行队列仅服务净化——消费 SanitizeTaskStore 的 QUEUED 项，
 * 前台通知进度；单项失败记录原因后继续下一项。
 *
 * 存量兼容（v1.5 用户裁决）：通知渠道 id 沿用 "compress"（渠道一旦创建不可改名，
 * 系统侧保留旧渠道名；文案改为净化口径）。
 */
@HiltWorker
class SanitizeWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val taskStore: SanitizeTaskStore,
    private val sanitizePipeline: SanitizePipeline,
    private val settings: AppSettings,
    private val mediaRepository: MediaRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching { setForeground(createForegroundInfo()) }
        var processed = 0
        while (true) {
            val task = taskStore.nextQueued() ?: break
            taskStore.markRunning(task.id)
            // 压缩功能已整体移除：队列仅 SANITIZE 一种类型（历史残留 COMPRESS 行已在 Store 读取层过滤）
            val result = runCatching {
                sanitizePipeline.sanitizeTask(
                    mediaItemId = task.mediaItemId,
                    sourcePath = task.sourcePath,
                    ext = task.sourcePath.substringAfterLast('.', ""),
                    category = task.category,
                    options = SanitizePipeline.Options(
                        keepGps = task.keepGps ?: settings.sanitizeKeepGpsSync(),
                        keepThumbnail = task.keepThumbnail ?: settings.sanitizeKeepThumbnailSync()
                    ),
                    requestedMode = SanitizeOutputMode.entries.firstOrNull { it.store == task.outputMode }
                )
            }.getOrElse {
                SanitizePipeline.Result(
                    false, task.beforeBytes, task.beforeBytes, emptyList(), null,
                    it.message ?: "未知错误"
                )
            }
            if (result.success) {
                // 覆盖模式产物落在原路径：同步索引体积（批量队列无 UI 层，须在此更新）
                if (result.outputPath == task.sourcePath && task.mediaItemId > 0) {
                    runCatching { mediaRepository.updateSize(task.mediaItemId, result.afterBytes) }
                }
                taskStore.markSuccess(task.id, result.afterBytes, result.removedSummary)
            } else {
                taskStore.markFailed(task.id, result.error ?: "净化失败")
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
            NotificationChannel(CHANNEL_ID, "净化队列", NotificationManager.IMPORTANCE_LOW)
        )
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("MyPhoto 后台处理中")
            .setContentText("串行队列处理净化任务，可继续使用相册")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIF_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "compress"   // 存量渠道 id 不变（系统侧渠道不可改名）
        const val NOTIF_ID = 1003
        const val KEY_PROCESSED = "processed"
    }
}
