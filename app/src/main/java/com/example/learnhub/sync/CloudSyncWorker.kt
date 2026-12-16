package com.example.learnhub.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        SyncServiceLocator.initialize(applicationContext)
        val engine = SyncServiceLocator.syncEngine
        val sessionProvider = SyncServiceLocator.sessionProvider

        if (!sessionProvider.isAuthenticated()) {
            return@withContext Result.success()
        }
        val activeUserId = sessionProvider.currentUserId() ?: return@withContext Result.success()

        try {
            val pushResult = engine.processPendingOperations(expectedOwnerUserId = activeUserId)
            when {
                pushResult.pausedForAuth || pushResult.pausedForAccountMismatch -> Result.success()
                pushResult.hasMoreReady -> {
                    SyncSchedulerImpl(applicationContext).scheduleImmediate()
                    Result.success()
                }
                pushResult.retried > 0 -> Result.retry()
                else -> Result.success()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (runAttemptCount < MAX_WORKER_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val UNIQUE_ONE_TIME_WORK = "roshani_cloud_sync_now"
        const val UNIQUE_PERIODIC_WORK = "roshani_cloud_sync_periodic"
        private const val MAX_WORKER_ATTEMPTS = 5
    }
}

class SyncSchedulerImpl(private val context: Context) : SyncScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context.applicationContext)

    private val connectedConstraints: Constraints
        get() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    override fun scheduleImmediate() {
        val request = OneTimeWorkRequestBuilder<CloudSyncWorker>()
            .setConstraints(connectedConstraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BackoffCalculator.BASE_DELAY_MS,
                TimeUnit.MILLISECONDS
            )
            .build()
        workManager.enqueueUniqueWork(
            CloudSyncWorker.UNIQUE_ONE_TIME_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    override fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<CloudSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(connectedConstraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BackoffCalculator.BASE_DELAY_MS,
                TimeUnit.MILLISECONDS
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            CloudSyncWorker.UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    override fun cancelAll() {
        workManager.cancelUniqueWork(CloudSyncWorker.UNIQUE_ONE_TIME_WORK)
        workManager.cancelUniqueWork(CloudSyncWorker.UNIQUE_PERIODIC_WORK)
    }
}
