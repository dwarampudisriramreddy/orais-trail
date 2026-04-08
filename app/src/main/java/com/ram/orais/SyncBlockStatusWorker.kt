package com.ram.orais

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

class SyncBlockStatusWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val auth = FirebaseAuth.getInstance()
        val firestore = FirebaseFirestore.getInstance()
        val sharedPreferences = applicationContext.getSharedPreferences(LoginActivity.PREFS_NAME, Context.MODE_PRIVATE)

        val userId = auth.currentUser?.uid ?: return Result.failure()

        return try {
            val document = firestore.collection("blocked_users").document(userId).get().await()
            val isBlocked = document.exists()
            sharedPreferences.edit().putBoolean(LoginActivity.KEY_IS_BLOCKED, isBlocked).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
