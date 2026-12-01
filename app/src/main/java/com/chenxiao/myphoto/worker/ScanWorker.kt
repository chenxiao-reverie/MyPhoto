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
import com.chenxiao.myphoto.data.scanner.MediaScanner
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ScanWorker（方案书 §16.1）：后台全库/增量扫描，进度 setProgress 上报（TaskProgressBar 消费）。
 * 前台 dataSync 服务防进程被杀（R6：5 万文件首扫耗时）。
 */
@HiltWorker
class ScanWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val scanner: MediaScanner
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_SCANNED = "scanned"
        const val KEY_TOTAL = "totalInDb"
        const val KEY_PROCESSING_TOTAL = "processingTotal"
        const val KEY_INSERTED = "inserted"
        const val KEY_REMOVED = "removed"
        const val CHANNEL_ID = "scan"
        const val NOTIF_ID = 1001
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching {
            setForeground(createForegroundInfo())
        } // 前台通知失败不阻塞扫描
        val result = scanner.scan { scanned, total ->
            setProgress(
                workDataOf(
                    KEY_SCANNED to scanned,
                    KEY_PROCESSING_TOTAL to total,
                    STATE_KEY to STATE_RUNNING
                )
            )
        }
        Result.success(
            workDataOf(
                KEY_TOTAL to result.totalInDb,
                KEY_INSERTED to result.inserted,
                KEY_REMOVED to result.removed,
                KEY_SCANNED to result.scannedFiles,
                STATE_KEY to STATE_DONE
            )
        )
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "索引扫描",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("MyPhoto 正在建立索引")
            .setContentText("扫描照片与视频中，请勿强行退出")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notification)
        }
    }
}

private const val STATE_KEY = "state"
private const val STATE_RUNNING = "running"
private const val STATE_DONE = "done"
