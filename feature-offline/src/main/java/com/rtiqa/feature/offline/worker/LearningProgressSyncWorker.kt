package com.rtiqa.feature.offline.worker

import android.content.Context
import androidx.work.WorkerParameters
import com.rtiqa.core.data.worker.OfflineSyncWorker

// Retain the persisted WorkManager class name for upgrades. Both schedulers use the same
// authenticated upload, retry policy and acknowledged-batch timestamp.
class LearningProgressSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : OfflineSyncWorker(appContext, workerParams) {
    companion object {
        const val WORK_NAME = "learning_progress_sync_work"
    }
}
