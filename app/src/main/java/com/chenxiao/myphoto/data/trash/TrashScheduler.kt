package com.chenxiao.myphoto.data.trash

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.worker.TrashRetentionWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 保留期检查调度（M4-T2）：
 * - 周期：unique periodic「myphoto_trash_retention」每 24h 一次（KEEP：已排期不重排，保留原始触发节奏）；
 * - 即时：unique one-time「myphoto_trash_retention_now」（KEEP：短时间内多次触发只跑一次），
 *   在 Activity 启动与用户修改保留期后调用，让「改短保留期可观察到删除通知」不必等到次日。
 */
@Singleton
class TrashScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val UNIQUE_PERIODIC = "myphoto_trash_retention"
        const val UNIQUE_NOW = "myphoto_trash_retention_now"
    }

    fun ensureScheduled() {
        val request = PeriodicWorkRequestBuilder<TrashRetentionWorker>(24, TimeUnit.HOURS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun checkNow() {
        val request = OneTimeWorkRequestBuilder<TrashRetentionWorker>().build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(UNIQUE_NOW, ExistingWorkPolicy.KEEP, request)
    }
}
