package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.crypto.E2eeCryptoManager
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.Repository
import com.example.di.AppModule
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.webrtc.PeerConnectionFactory

class SathiChatApp : Application() {

    val firebaseAuth: FirebaseAuth
        get() = AppModule.provideFirebaseAuth()

    val firestore: FirebaseFirestore
        get() = AppModule.provideFirebaseFirestore(applicationContext)

    val preferences: UserPreferencesRepository
        get() = AppModule.providePreferencesRepository(applicationContext)

    val cryptoManager: E2eeCryptoManager
        get() = AppModule.provideCryptoManager(applicationContext)

    val repository: Repository
        get() = AppModule.provideRepository(applicationContext)

    override fun onCreate() {
        super.onCreate()
        AppModule.init(applicationContext)

        runCatching {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
        }

        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return

            val messageChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Encrypted Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming Sathi Chat encrypted message notifications"
            }

            val callChannel = NotificationChannel(
                CHANNEL_CALLS,
                "Audio & Video Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming Sathi Chat audio and video call alerts"
                enableVibration(true)
            }

            manager.createNotificationChannel(messageChannel)
            manager.createNotificationChannel(callChannel)
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "sathi_messages"
        const val CHANNEL_CALLS = "sathi_calls"
    }
}
