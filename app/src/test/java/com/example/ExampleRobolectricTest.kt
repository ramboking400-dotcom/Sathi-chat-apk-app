package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.E2eeCryptoManager
import com.example.data.local.DeletionPolicy
import com.example.data.model.ChatThread
import com.example.data.model.MessageStatus
import com.example.data.model.VideoQualityOption
import com.example.di.AppModule
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Sathi Chat branding`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Sathi Chat", appName)
    }

    @Test
    fun `e2ee crypto performs cross-peer text and binary roundtrip with AAD verification`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val alicePrefs = baseContext.getSharedPreferences("alice_test_prefs", Context.MODE_PRIVATE)
        val bobPrefs = baseContext.getSharedPreferences("bob_test_prefs", Context.MODE_PRIVATE)
        alicePrefs.edit().clear().commit()
        bobPrefs.edit().clear().commit()

        val alice = E2eeCryptoManager(
            object : android.content.ContextWrapper(baseContext) {
                override fun getSharedPreferences(name: String?, mode: Int) = alicePrefs
            }
        )
        val bob = E2eeCryptoManager(
            object : android.content.ContextWrapper(baseContext) {
                override fun getSharedPreferences(name: String?, mode: Int) = bobPrefs
            }
        )

        val alicePub = alice.getPublicKeyBase64()
        val bobPub = bob.getPublicKeyBase64()
        assertNotEquals(alicePub, bobPub)

        val chatId = "alice_bob"
        val secretText = "Hi! Strictly confidential E2EE message."
        val encrypted = alice.encryptText(secretText, bobPub, chatId)
        assertNotEquals(secretText, encrypted.ciphertextBase64)

        val decrypted = bob.decryptText(encrypted.ciphertextBase64, encrypted.nonceBase64, alicePub, chatId)
        assertTrue(decrypted.isSuccess)
        assertEquals(secretText, decrypted.getOrThrow())

        // Tampering with AAD (wrong chatId) must fail authentication
        val wrongAad = bob.decryptText(encrypted.ciphertextBase64, encrypted.nonceBase64, alicePub, "wrong_chat")
        assertTrue(wrongAad.isFailure)

        // Binary payload (media/document) round-trip
        val rawPdf = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37)
        val encBytes = bob.encryptBytes(rawPdf, alicePub, chatId)
        val decBytes = alice.decryptBytes(encBytes.ciphertextBase64, encBytes.nonceBase64, bobPub, chatId)
        assertTrue(decBytes.isSuccess)
        assertArrayEquals(rawPdf, decBytes.getOrThrow())

        // Safety fingerprint is symmetric regardless of key order
        assertEquals(
            E2eeCryptoManager.computeSafetyFingerprint(alicePub, bobPub),
            E2eeCryptoManager.computeSafetyFingerprint(bobPub, alicePub)
        )
    }

    @Test
    fun `phone normalization hashing and domain rules behave consistently`() {
        val normalized = E2eeCryptoManager.normalizePhoneE164("(555) 234-5678", "+1")
        assertEquals("+15552345678", normalized)
        assertEquals(normalized, E2eeCryptoManager.normalizePhoneE164("+1 555 234 5678"))
        assertEquals(64, E2eeCryptoManager.sha256Hex(normalized).length)
        assertTrue(E2eeCryptoManager.maskPhone(normalized).contains("••••"))

        assertEquals(VideoQualityOption.UHD_4K, VideoQualityOption.fromWire("4K"))
        assertEquals(VideoQualityOption.HD_1000P, VideoQualityOption.fromWire("1000p"))
        assertEquals(1000, VideoQualityOption.HD_1000P.height)
        assertEquals(VideoQualityOption.HD_700P, VideoQualityOption.fromWire("700p"))
        assertEquals(700, VideoQualityOption.HD_700P.height)

        assertEquals(DeletionPolicy.ON_LEAVE_CHAT, DeletionPolicy.fromString("ON_LEAVE_CHAT"))
        assertEquals(DeletionPolicy.ON_APP_CLOSE, DeletionPolicy.fromString("ON_APP_CLOSE"))
        assertEquals(DeletionPolicy.ON_LOGOUT, DeletionPolicy.fromString("ON_LOGOUT"))
        assertEquals(MessageStatus.READ, MessageStatus.fromString("READ"))

        val thread = ChatThread(
            uidA = "u1",
            uidB = "u2",
            uidAName = "Asha",
            uidBName = "Rohan",
            uidAPublicKey = "pkA",
            uidBPublicKey = "pkB"
        )
        assertEquals("u2", thread.peerUid("u1"))
        assertEquals("Rohan", thread.peerName("u1"))
        assertEquals("pkB", thread.peerPublicKey("u1"))
        assertEquals("u1", thread.peerUid("u2"))
    }

    @Test
    fun `app module provides consistent singleton managers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppModule.init(context)
        assertSame(AppModule.provideCryptoManager(context), AppModule.provideCryptoManager(context))
        assertSame(
            AppModule.providePreferencesRepository(context),
            AppModule.providePreferencesRepository(context)
        )
        assertSame(AppModule.provideMediaHelper(context), AppModule.provideMediaHelper(context))
        assertSame(AppModule.provideFirebaseAuth(context), AppModule.provideFirebaseAuth())
    }

    @Test
    fun `firebase config and AppCheck initialization behave safely with and without debug token`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }
        val app = com.google.firebase.FirebaseApp.getInstance()
        val storePrefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.${app.persistenceKey}",
            Context.MODE_PRIVATE
        )
        val metaPrefs = context.getSharedPreferences("sathi_appcheck_meta", Context.MODE_PRIVATE)

        // Reset clean state and simulate stale auto-generated unregistered random secret
        metaPrefs.edit().clear().commit()
        storePrefs.edit().putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", "stale-random-uuid").commit()

        // Without an explicit FIREBASE_APPCHECK_DEBUG_TOKEN, stale secret must be cleared so Auth isn't blocked
        com.example.security.configureAppCheck(context, null)
        assertEquals(null, storePrefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null))

        // With explicit FIREBASE_APPCHECK_DEBUG_TOKEN in launch Intent, secret must be committed synchronously
        val tokenIntent = android.content.Intent().putExtra(
            "FIREBASE_APPCHECK_DEBUG_TOKEN",
            "00000000-0000-4000-8000-000000000001"
        )
        com.example.security.configureAppCheck(context, tokenIntent)
        assertEquals(
            "00000000-0000-4000-8000-000000000001",
            storePrefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
        )
        assertEquals(
            "00000000-0000-4000-8000-000000000001",
            metaPrefs.getString("explicit_debug_token", null)
        )
        org.junit.Assert.assertNotNull(com.google.firebase.appcheck.FirebaseAppCheck.getInstance())

        // Verify generated Firebase resources for Sathi Chat package match
        assertEquals("gen-lang-client-0838229723", context.getString(R.string.project_id))
        assertTrue(context.getString(R.string.default_web_client_id).endsWith(".apps.googleusercontent.com"))
        assertTrue(context.getString(R.string.firestore_database_id).isNotBlank())

        metaPrefs.edit().clear().commit()
        storePrefs.edit().clear().commit()
    }
}
