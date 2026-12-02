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
import com.chenxiao.myphoto.data.repository.TemplateRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.tasks.CompressTask
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import com.chenxiao.myphoto.media.compress.CompressExecutor
import com.chenxiao.myphoto.media.metadata.SanitizePipeline
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 压缩队列 Worker（M6-T4，方案书 §16.8）：串行消费 CompressTaskStore 的 QUEUED 项，
 * 前台通知进度；单项失败记录原因后继续下一项。
 * M7-T4：分派 SANITIZE 任务 → SanitizePipeline（验证失败保原文件，失败记录继续）。
 */
@HiltWorker
class CompressWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val taskStore: CompressTaskStore,
    private val executor: CompressExecutor,
    private val templateRepository: TemplateRepository,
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
            when (task.type) {
                CompressTask.TYPE_SANITIZE -> {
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
                            requestedMode = CompressOutputMode.entries.firstOrNull { it.store == task.outputMode }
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
                }
                else -> {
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
                }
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
            .setContentTitle("MyPhoto 后台处理中")
            .setContentText("串行队列处理压缩/净化任务，可继续使用相册")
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
