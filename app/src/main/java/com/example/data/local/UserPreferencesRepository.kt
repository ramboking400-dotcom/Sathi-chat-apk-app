package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sathiDataStore by preferencesDataStore(name = "sathi_chat_prefs")

enum class ThemeMode(val label: String) {
    DARK("Dark Navy"),
    LIGHT("Light"),
    SYSTEM("System Default");

    companion object {
        fun fromString(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: DARK
    }
}

enum class DeletionPolicy(val title: String, val description: String) {
    ON_LEAVE_CHAT(
        "Delete when leaving chat",
        "Wipes conversation messages and shared files as soon as you leave the chat screen."
    ),
    ON_APP_CLOSE(
        "Delete when closing app",
        "Retains active chat while navigating inside Sathi Chat, but wipes messages when the app terminates."
    ),
    ON_LOGOUT(
        "Delete on account logout",
        "Keeps encrypted history during your session and deletes messages/files for both devices on logout."
    ),
    NEVER(
        "Keep until manual clear",
        "Retains E2EE messages unless the 5-second Hi/Hello rule, capture protection, or manual logout triggers."
    );

    companion object {
        fun fromString(raw: String?): DeletionPolicy =
            entries.firstOrNull { it.name == raw } ?: ON_LOGOUT
    }
}

data class LocalAppPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val localDeviceId: String = "",
    val biometricLockEnabled: Boolean = false,
    val deletionPolicy: DeletionPolicy = DeletionPolicy.ON_LOGOUT
)

class UserPreferencesRepository(private val context: Context) {

    private val themeKey = stringPreferencesKey("theme_mode")
    private val deviceIdKey = stringPreferencesKey("local_device_id")
    private val biometricKey = booleanPreferencesKey("biometric_lock_enabled")
    private val deletionPolicyKey = stringPreferencesKey("deletion_policy")

    val preferencesFlow: Flow<LocalAppPreferences> = context.sathiDataStore.data.map { prefs ->
        LocalAppPreferences(
            themeMode = ThemeMode.fromString(prefs[themeKey]),
            localDeviceId = prefs[deviceIdKey].orEmpty(),
            biometricLockEnabled = prefs[biometricKey] ?: false,
            deletionPolicy = DeletionPolicy.fromString(prefs[deletionPolicyKey])
        )
    }

    suspend fun getOrCreateLocalDeviceId(): String {
        val current = context.sathiDataStore.data.first()[deviceIdKey]
        if (!current.isNullOrBlank()) return current
        val generated = "dev_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        context.sathiDataStore.edit { it[deviceIdKey] = generated }
        return generated
    }

    fun getDeviceModelName(): String {
        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL
        return "$manufacturer $model".take(100)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.sathiDataStore.edit { it[themeKey] = mode.name }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.sathiDataStore.edit { it[biometricKey] = enabled }
    }

    suspend fun setDeletionPolicy(policy: DeletionPolicy) {
        context.sathiDataStore.edit { it[deletionPolicyKey] = policy.name }
    }
}
