package com.voicetwin.models.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.voicetwin.models.DownloadLauncher
import com.voicetwin.models.FailReason
import com.voicetwin.models.LaunchStatus
import com.voicetwin.models.PackDownloadRunner
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** One unique work per pack ("download-<id>", KEEP), so a double tap never starts two downloads. */
class WorkManagerLauncher(private val wm: WorkManager) : DownloadLauncher {

    override val status: Flow<Map<String, LaunchStatus>> =
        wm.getWorkInfosByTagFlow(TAG).map { infos ->
            infos.mapNotNull { info -> packId(info)?.let { Triple(it, enqueuedAt(info), info) } }
                .groupBy { it.first }
                .mapValues { (_, runs) -> toStatus(runs.maxBy { it.second }.third) }
        }

    override fun enqueue(id: String) {
        val req = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_PACK_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag("$PACK_TAG$id")
            .addTag("$TIME_TAG${System.currentTimeMillis()}")
            .build()
        wm.enqueueUniqueWork(uniqueName(id), ExistingWorkPolicy.KEEP, req)
    }

    override fun cancel(id: String) {
        wm.cancelUniqueWork(uniqueName(id))
    }

    private fun toStatus(info: WorkInfo): LaunchStatus = when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> LaunchStatus.Queued
        WorkInfo.State.RUNNING ->
            if (info.progress.getBoolean(ModelDownloadWorker.KEY_INSTALLING, false)) LaunchStatus.Installing
            else LaunchStatus.Running(
                info.progress.getLong(ModelDownloadWorker.KEY_DONE, 0),
                info.progress.getLong(ModelDownloadWorker.KEY_TOTAL, 0),
            )
        WorkInfo.State.SUCCEEDED -> LaunchStatus.Succeeded
        WorkInfo.State.FAILED -> LaunchStatus.Failed(
            info.outputData.getString(ModelDownloadWorker.KEY_REASON)
                ?.let { runCatching { FailReason.valueOf(it) }.getOrNull() } ?: FailReason.IO,
            info.outputData.getString(ModelDownloadWorker.KEY_DETAIL) ?: "",
        )
        WorkInfo.State.CANCELLED -> LaunchStatus.Cancelled
    }

    companion object {
        const val TAG = "model-download"
        private const val PACK_TAG = "pack:"
        private const val TIME_TAG = "t:"
        fun uniqueName(id: String) = "download-$id"
        private fun packId(info: WorkInfo) = info.tags.firstOrNull { it.startsWith(PACK_TAG) }?.removePrefix(PACK_TAG)
        private fun enqueuedAt(info: WorkInfo) =
            info.tags.firstOrNull { it.startsWith(TIME_TAG) }?.removePrefix(TIME_TAG)?.toLongOrNull() ?: 0L
    }
}

/** Builds [ModelDownloadWorker] with its dependencies; registered in the app's WorkManager config. */
class ModelsWorkerFactory @Inject constructor(private val runner: PackDownloadRunner) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        if (workerClassName == ModelDownloadWorker::class.java.name) ModelDownloadWorker(appContext, workerParameters, runner)
        else null
}
