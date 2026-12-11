package com.voicetwin.models.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.voicetwin.models.FailReason
import com.voicetwin.models.InstallResult
import com.voicetwin.models.PackDownloadRunner

/**
 * Downloads and installs one pack. If the system stops the worker (e.g. the 10-minute limit),
 * WorkManager reschedules it and the downloader resumes from its `.part` file.
 */
class ModelDownloadWorker(
    ctx: Context,
    params: WorkerParameters,
    private val runner: PackDownloadRunner,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_PACK_ID) ?: return Result.failure()
        var lastPct = -1L
        var lastInstalling = false
        val r = runner.run(id) { p ->
            val pct = if (p.total > 0) p.done * 100 / p.total else 0
            if (pct != lastPct || p.installing != lastInstalling) {
                lastPct = pct
                lastInstalling = p.installing
                setProgressAsync(workDataOf(KEY_DONE to p.done, KEY_TOTAL to p.total, KEY_INSTALLING to p.installing))
            }
        }
        return when (r) {
            is InstallResult.Ok -> Result.success()
            is InstallResult.Failed ->
                if (r.reason == FailReason.IO && runAttemptCount < MAX_RETRIES) Result.retry()
                else Result.failure(workDataOf(KEY_REASON to r.reason.name, KEY_DETAIL to r.detail))
        }
    }

    companion object {
        const val KEY_PACK_ID = "packId"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_INSTALLING = "installing"
        const val KEY_REASON = "reason"
        const val KEY_DETAIL = "detail"
        private const val MAX_RETRIES = 3
    }
}
