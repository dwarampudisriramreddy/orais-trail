package com.ram.orais

import android.app.Application
import androidx.work.*
import java.util.concurrent.TimeUnit

class OraiApp : Application() {

    override fun onCreate() {
        super.onCreate()
        setupBlockStatusSync()
    }

    private fun setupBlockStatusSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        // Set the sync to run every 15 minutes (the minimum allowed for periodic work)
        val syncRequest = PeriodicWorkRequestBuilder<SyncBlockStatusWorker>(
            15, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "block_status_sync",
            ExistingPeriodicWorkPolicy.REPLACE, // Use REPLACE to ensure the latest work request is used
            syncRequest
        )
    }
}
