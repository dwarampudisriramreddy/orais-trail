package com.ram.orais

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.SignInButton
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore
    private lateinit var googleSignInHelper: GoogleSignInHelper
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var authStateListener: FirebaseAuth.AuthStateListener


    companion object {
        const val PREFS_NAME = "OraiPrefs"
        const val KEY_IS_BLOCKED = "is_blocked"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = FirebaseAuth.getInstance()
        firestore = FirebaseFirestore.getInstance()
        googleSignInHelper = GoogleSignInHelper(this)
        sharedPreferences = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val googleSignInButton: SignInButton = findViewById(R.id.googleSignInButton)
        googleSignInButton.setOnClickListener { signIn() }

        setupAuthStateListener()
    }

    private fun setupAuthStateListener() {
        authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            user?.let {
                // User is signed in
                if (isUserBlockedLocally()) {
                    blockUserAndSignOut("Your account is blocked. Please contact support at: +918712338488")
                } else {
                    checkUserStatusFromServer(it)
                }
            }
            // else: User is signed out, do nothing and show the login UI.
        }
    }

    override fun onStart() {
        super.onStart()
        auth.addAuthStateListener(authStateListener)
    }

    override fun onStop() {
        super.onStop()
        auth.removeAuthStateListener(authStateListener)
    }

    private fun isUserBlockedLocally(): Boolean {
        return sharedPreferences.getBoolean(KEY_IS_BLOCKED, false)
    }

    private fun setBlockedStatusLocally(isBlocked: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_IS_BLOCKED, isBlocked).apply()
    }

    private fun signIn() {
        val signInIntent = googleSignInHelper.getSignInIntent()
        googleSignInLauncher.launch(signInIntent)
    }

    private val googleSignInLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)!!
                firebaseAuthWithGoogle(account.idToken!!)
            } catch (e: ApiException) {
                Toast.makeText(this, "Google Sign-In failed.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun firebaseAuthWithGoogle(idToken: String) {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential)
            .addOnCompleteListener(this) { task ->
                if (task.isSuccessful && task.result?.user != null) {
                    // AuthStateListener will handle the user state change
                } else {
                    Toast.makeText(this, "Firebase authentication failed.", Toast.LENGTH_SHORT).show()
                }
            }
    }

    private fun checkUserStatusFromServer(user: FirebaseUser) {
        firestore.collection("blocked_users").document(user.uid).get()
            .addOnSuccessListener { document ->
                val isBlocked = document.exists()
                setBlockedStatusLocally(isBlocked) // Cache the latest status
                if (isBlocked) {
                    blockUserAndSignOut("Your account has been blocked. Please contact the administrator at: +918712338488")
                } else {
                    proceedToMainApp()
                }
            }
            .addOnFailureListener { 
                // This happens when offline. Rely on the cached value.
                if (isUserBlockedLocally()) {
                    blockUserAndSignOut("Your account is blocked. Please connect to the internet to verify your status.")
                } else {
                    // Allow offline access if not blocked locally
                    proceedToMainApp()
                }
            }
    }

    private fun proceedToMainApp() {
        if (!isFinishing) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    private fun blockUserAndSignOut(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        auth.signOut()
        googleSignInHelper.googleSignInClient.signOut()
    }
}
