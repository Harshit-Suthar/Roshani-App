package com.example.learnhub.files

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.learnhub.sync.BackoffCalculator
import com.example.learnhub.sync.SyncServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

interface FileTransferScheduler {
    fun scheduleImmediate()
    fun cancelAll()
}

object NoOpFileTransferScheduler : FileTransferScheduler {
    override fun scheduleImmediate() {}
    override fun cancelAll() {}
}

class FileTransferSchedulerImpl(private val context: Context) : FileTransferScheduler {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context.applicationContext)

    override fun scheduleImmediate() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<FileTransferWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BackoffCalculator.BASE_DELAY_MS,
                TimeUnit.MILLISECONDS
            )
            .build()
        workManager.enqueueUniqueWork(
            FileTransferWorker.UNIQUE_UPLOAD_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    override fun cancelAll() {
        workManager.cancelUniqueWork(FileTransferWorker.UNIQUE_UPLOAD_WORK)
    }
}

class FileTransferWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        SyncServiceLocator.initialize(applicationContext)
        val sessionProvider = SyncServiceLocator.sessionProvider
        if (!sessionProvider.isAuthenticated()) {
            return@withContext Result.success()
        }
        val activeUid = sessionProvider.currentUserId() ?: return@withContext Result.success()

        try {
            val report = SyncServiceLocator.fileTransferManager.processPendingUploads(
                expectedOwnerUserId = activeUid
            )
            when {
                report.pausedForAccountMismatch || report.pausedForAuth -> Result.success()
                report.retried > 0 -> Result.retry()
                else -> Result.success()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val UNIQUE_UPLOAD_WORK = "roshani_file_transfer_upload"
        private const val MAX_ATTEMPTS = 5
    }
}
