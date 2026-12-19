package com.rtiqa.core.data.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rtiqa.core.data.di.AppDiContainer
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.logging.RtiqaLog
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager CoroutineWorker for executing offline synchronization.
 */
open class OfflineSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val tag = "OfflineSyncWorker"

    override suspend fun doWork(): Result {
        RtiqaLog.i(tag, "Executing background offline synchronization task...")

        val container = AppDiContainer.getInstance(applicationContext)
        return when (val result = container.offlineSyncManager.syncPendingItemsNow()) {
            is RtiqaResult.Success -> Result.success()
            is RtiqaResult.Error -> {
                val code = (result.error as? RtiqaError.NetworkError)?.statusCode
                if (result.error is RtiqaError.AuthError || (code != null && code in 400..499 && code !in listOf(408,429)))
                    Result.failure() else Result.retry()
            }
            else -> Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "rtiqa_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "rtiqa_immediate_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val syncWorkRequest = PeriodicWorkRequestBuilder<OfflineSyncWorker>(
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                syncWorkRequest
            )
        }

        fun triggerImmediateSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val syncWorkRequest = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                syncWorkRequest
            )
        }
    }
}
