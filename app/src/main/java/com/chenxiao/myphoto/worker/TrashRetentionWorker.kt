package com.chenxiao.myphoto.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.chenxiao.myphoto.data.trash.TrashRetention
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * TrashRetentionWorker（方案书 §16.5，M4-T2）：每日 / 启动即时 / 改保留期后触发一次保留期检查。
 * 纯 IO 短任务，不走前台服务；异常不吞——记 logcat 并返回 success（下次周期再跑，避免无意义重试风暴）。
 */
@HiltWorker
class TrashRetentionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val retention: TrashRetention
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_DELETED = "deleted"
        const val KEY_EXPIRING = "expiringSoon"
        private const val TAG = "TrashRetention"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val outcome = runCatching { retention.runOnce() }
            .onFailure { Log.w(TAG, "保留期检查失败", it) }
            .getOrNull()
            ?: return@withContext Result.success()
        Result.success(
            workDataOf(
                KEY_DELETED to outcome.deleted,
                KEY_EXPIRING to outcome.expiringSoon
            )
        )
    }
}
