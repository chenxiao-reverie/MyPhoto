package com.chenxiao.myphoto.data.scanner

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chenxiao.myphoto.worker.ScanWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 扫描调度（方案书 §13 数据流）：unique work。
 * KEEP 策略：已有进行中的扫描则跳过（幂等增量）；
 * 首扫 / 增量刷新 / 重扫均走同一入口（比对天然增量）。
 */
@Singleton
class ScanScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val UNIQUE_SCAN = "myphoto_scan"
    }

    fun ensureScan() {
        val request = OneTimeWorkRequestBuilder<ScanWorker>().build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(UNIQUE_SCAN, ExistingWorkPolicy.KEEP, request)
    }
}
