package com.example.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val META_PREFS_NAME = "sathi_appcheck_meta"
private const val META_EXPLICIT_TOKEN_KEY = "explicit_debug_token"
private const val DEBUG_TOKEN_RES = "app_check_debug_token"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

/**
 * Configures Firebase App Check before any ViewModel or Firebase operation runs.
 * Must be invoked in `MainActivity.onCreate()` (never in `Application.onCreate()`)
 * so launch intent extras carrying debug tokens are captured synchronously.
 *
 * Security invariant:
 * - In debug builds, installs [DebugAppCheckProviderFactory] when an explicit debug token
 *   is provided via launch Intent extra (`FIREBASE_APPCHECK_DEBUG_TOKEN`), string resource
 *   (`app_check_debug_token`), or previously verified explicit configuration. Avoids
 *   installing an unregistered random debug secret that causes HTTP 403 App Check token
 *   exchange failures and blocks Firebase Phone/Email authentication.
 * - Installs [RecaptchaAppCheckProviderFactory] when a non-empty `recaptcha_site_key`
 *   resource is configured.
 */
@SuppressLint("ApplySharedPref", "DiscouragedApi")
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val app = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        } ?: return

        val persistenceKey = app.persistenceKey
        val debugStorePrefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val metaPrefs = context.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)

        if (BuildConfig.DEBUG) {
            val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val resDebugToken = resolveStringResource(context, DEBUG_TOKEN_RES)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val explicitStoredToken = metaPrefs.getString(META_EXPLICIT_TOKEN_KEY, null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val configuredDebugToken = intentDebugToken ?: resDebugToken ?: explicitStoredToken

            if (configuredDebugToken != null) {
                // Synchronous commit ensures DebugAppCheckProviderFactory reads the token immediately.
                debugStorePrefs.edit()
                    .putString(DEBUG_SECRET_KEY, configuredDebugToken)
                    .commit()
                metaPrefs.edit()
                    .putString(META_EXPLICIT_TOKEN_KEY, configuredDebugToken)
                    .commit()

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed with explicit debug token.")
                return
            }

            // Clear any auto-generated unregistered random debug secret from earlier launches.
            if (debugStorePrefs.contains(DEBUG_SECRET_KEY)) {
                debugStorePrefs.edit().remove(DEBUG_SECRET_KEY).commit()
            }

            val recaptchaSiteKey = resolveStringResource(context, RECAPTCHA_SITE_KEY_RES)
            if (!recaptchaSiteKey.isNullOrBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed in debug build.")
            } else {
                Log.i(
                    TAG,
                    "No explicit App Check debug token or reCAPTCHA site key configured; " +
                        "skipping DebugAppCheckProviderFactory so Firebase Auth OTP requests are not blocked."
                )
            }
        } else {
            val recaptchaSiteKey = resolveStringResource(context, RECAPTCHA_SITE_KEY_RES)
            if (!recaptchaSiteKey.isNullOrBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.w(TAG, "recaptcha_site_key string resource not found; configure for release App Check.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

@SuppressLint("DiscouragedApi")
private fun resolveStringResource(context: Context, name: String): String? {
    val resId = context.resources.getIdentifier(name, "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId) }.getOrNull()
}

