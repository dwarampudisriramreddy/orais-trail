package com.ram.orais

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class NetworkStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ConnectivityManager.CONNECTIVITY_ACTION) {
            return
        }

        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetworkInfo
        val isConnected = activeNetwork?.isConnectedOrConnecting == true

        if (isConnected) {
            // Sync block status when network is available
            syncBlockStatus(context)
        }
    }

    private fun syncBlockStatus(context: Context) {
        val auth = FirebaseAuth.getInstance()
        val firestore = FirebaseFirestore.getInstance()
        val sharedPreferences = context.getSharedPreferences(LoginActivity.PREFS_NAME, Context.MODE_PRIVATE)

        auth.currentUser?.uid?.let { userId ->
            firestore.collection("blocked_users").document(userId).get()
                .addOnSuccessListener { document ->
                    val isBlocked = document.exists()
                    sharedPreferences.edit().putBoolean(LoginActivity.KEY_IS_BLOCKED, isBlocked).apply()
                }
                .addOnFailureListener {
                    // Don't do anything on failure, we'll try again next time network is available
                }
        }
    }
}
