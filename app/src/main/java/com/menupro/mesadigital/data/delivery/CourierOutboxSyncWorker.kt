package com.menupro.mesadigital.data.delivery

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CourierSyncWorkerEntryPoint {
    fun syncManager(): CourierOfflineSyncManager
}

class CourierOutboxSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            CourierSyncWorkerEntryPoint::class.java
        )
        val outcome = entryPoint.syncManager().flushOutbox()
        return if (outcome.remainingCount == 0) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}

