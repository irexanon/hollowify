package me.eternal.purrfect.task

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class AnnouncementCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = Result.success()
}
