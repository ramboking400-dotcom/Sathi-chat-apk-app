package com.example.di

import android.content.Context
import com.example.R
import com.example.crypto.E2eeCryptoManager
import com.example.crypto.EncryptedMediaHelper
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.AuthAndUserRepository
import com.example.data.repository.CallRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.ContactsRepository
import com.example.data.repository.Repository
import com.example.notifications.SathiNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Thread-safe Singleton Dependency Injection module for Sathi Chat.
 *
 * Provides centralized instances of [FirebaseFirestore] (bound to the provisioned named
 * database ID), [FirebaseAuth], E2EE cryptography managers, and domain repositories.
 */
object AppModule {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var firestoreInstance: FirebaseFirestore? = null

    @Volatile
    private var cryptoManagerInstance: E2eeCryptoManager? = null

    @Volatile
    private var preferencesInstance: UserPreferencesRepository? = null

    @Volatile
    private var mediaHelperInstance: EncryptedMediaHelper? = null

    @Volatile
    private var repositoryInstance: Repository? = null

    @Volatile
    private var authUserRepositoryInstance: AuthAndUserRepository? = null

    @Volatile
    private var chatRepositoryInstance: ChatRepository? = null

    @Volatile
    private var contactsRepositoryInstance: ContactsRepository? = null

    @Volatile
    private var callRepositoryInstance: CallRepository? = null

    @Volatile
    private var notificationHelperInstance: SathiNotificationHelper? = null

    fun init(context: Context) {
        if (appContext == null) {
            synchronized(this) {
                if (appContext == null) {
                    appContext = context.applicationContext
                }
            }
        }
    }

    private fun requireAppContext(context: Context?): Context {
        val resolved = context?.applicationContext ?: appContext
        return checkNotNull(resolved) {
            "AppModule.init(context) must be called before requesting dependencies without a Context."
        }.also { init(it) }
    }

    fun provideFirebaseAuth(context: Context? = null): FirebaseAuth {
        val ctx = context?.applicationContext ?: appContext
        if (ctx != null && FirebaseApp.getApps(ctx).isEmpty()) {
            FirebaseApp.initializeApp(ctx)
        }
        return Firebase.auth
    }

    fun provideFirebaseFirestore(context: Context? = null): FirebaseFirestore {
        return firestoreInstance ?: synchronized(this) {
            firestoreInstance ?: run {
                val ctx = requireAppContext(context)
                if (FirebaseApp.getApps(ctx).isEmpty()) {
                    FirebaseApp.initializeApp(ctx)
                }
                val databaseId = ctx.getString(R.string.firestore_database_id)
                FirebaseFirestore.getInstance(databaseId).also { firestoreInstance = it }
            }
        }
    }

    fun provideCryptoManager(context: Context? = null): E2eeCryptoManager {
        return cryptoManagerInstance ?: synchronized(this) {
            cryptoManagerInstance ?: E2eeCryptoManager(requireAppContext(context)).also {
                cryptoManagerInstance = it
            }
        }
    }

    fun providePreferencesRepository(context: Context? = null): UserPreferencesRepository {
        return preferencesInstance ?: synchronized(this) {
            preferencesInstance ?: UserPreferencesRepository(requireAppContext(context)).also {
                preferencesInstance = it
            }
        }
    }

    fun provideMediaHelper(context: Context? = null): EncryptedMediaHelper {
        return mediaHelperInstance ?: synchronized(this) {
            mediaHelperInstance ?: EncryptedMediaHelper(
                context = requireAppContext(context),
                cryptoManager = provideCryptoManager(context)
            ).also { mediaHelperInstance = it }
        }
    }

    fun provideRepository(context: Context? = null): Repository {
        return repositoryInstance ?: synchronized(this) {
            repositoryInstance ?: Repository(
                db = provideFirebaseFirestore(context),
                cryptoManager = provideCryptoManager(context),
                mediaHelper = provideMediaHelper(context),
                preferences = providePreferencesRepository(context),
                auth = provideFirebaseAuth()
            ).also { repositoryInstance = it }
        }
    }

    fun provideAuthAndUserRepository(context: Context? = null): AuthAndUserRepository {
        return authUserRepositoryInstance ?: synchronized(this) {
            authUserRepositoryInstance ?: AuthAndUserRepository(
                db = provideFirebaseFirestore(context),
                cryptoManager = provideCryptoManager(context),
                preferences = providePreferencesRepository(context),
                auth = provideFirebaseAuth()
            ).also { authUserRepositoryInstance = it }
        }
    }

    fun provideChatRepository(context: Context? = null): ChatRepository {
        return chatRepositoryInstance ?: synchronized(this) {
            chatRepositoryInstance ?: ChatRepository(
                db = provideFirebaseFirestore(context),
                cryptoManager = provideCryptoManager(context),
                mediaHelper = provideMediaHelper(context),
                auth = provideFirebaseAuth()
            ).also { chatRepositoryInstance = it }
        }
    }

    fun provideContactsRepository(context: Context? = null): ContactsRepository {
        return contactsRepositoryInstance ?: synchronized(this) {
            contactsRepositoryInstance ?: ContactsRepository(
                context = requireAppContext(context),
                db = provideFirebaseFirestore(context),
                auth = provideFirebaseAuth()
            ).also { contactsRepositoryInstance = it }
        }
    }

    fun provideCallRepository(context: Context? = null): CallRepository {
        return callRepositoryInstance ?: synchronized(this) {
            callRepositoryInstance ?: CallRepository(
                db = provideFirebaseFirestore(context),
                auth = provideFirebaseAuth()
            ).also { callRepositoryInstance = it }
        }
    }

    fun provideNotificationHelper(context: Context? = null): SathiNotificationHelper {
        return notificationHelperInstance ?: synchronized(this) {
            notificationHelperInstance ?: SathiNotificationHelper(requireAppContext(context)).also {
                notificationHelperInstance = it
            }
        }
    }

    fun provideCoreChatRepository(context: Context? = null): com.example.repository.ChatRepository {
        return com.example.repository.ChatRepository(
            db = provideFirebaseFirestore(context),
            auth = provideFirebaseAuth(),
            cryptoManager = provideCryptoManager(context),
            mediaHelper = provideMediaHelper(context),
            preferences = providePreferencesRepository(context)
        )
    }
}
