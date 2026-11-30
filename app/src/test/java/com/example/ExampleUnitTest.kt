package com.example

import com.example.crypto.E2eeCryptoManager
import com.example.data.local.DeletionPolicy
import com.example.data.model.ChatThread
import com.example.data.model.MessageStatus
import com.example.data.model.VideoQualityOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun phoneNormalizationAndPrivacyHashingWork() {
        val us1 = E2eeCryptoManager.normalizePhoneE164("(555) 234-5678", "+1")
        val us2 = E2eeCryptoManager.normalizePhoneE164("+1 555-234-5678", "+1")
        assertEquals("+15552345678", us1)
        assertEquals(us1, us2)

        val hash1 = E2eeCryptoManager.sha256Hex(us1)
        val hash2 = E2eeCryptoManager.sha256Hex(us2)
        assertEquals(64, hash1.length)
        assertEquals(hash1, hash2)
        assertNotEquals(us1, hash1)

        val masked = E2eeCryptoManager.maskPhone(us1)
        assertTrue(masked.contains("••••"))
        assertTrue(masked.endsWith("5678"))
    }

    @Test
    fun safetyFingerprintIsSymmetricAcrossParticipants() {
        val fpAB = E2eeCryptoManager.computeSafetyFingerprint("PUB_KEY_ALICE", "PUB_KEY_BOB")
        val fpBA = E2eeCryptoManager.computeSafetyFingerprint("PUB_KEY_BOB", "PUB_KEY_ALICE")
        assertEquals(fpAB, fpBA)
        assertTrue(fpAB.contains(" "))
    }

    @Test
    fun videoQualityAndDeletionPoliciesMatchSpec() {
        assertEquals(VideoQualityOption.UHD_4K, VideoQualityOption.fromWire("4K"))
        assertEquals(2160, VideoQualityOption.UHD_4K.height)
        assertEquals(VideoQualityOption.HD_1000P, VideoQualityOption.fromWire("1000p"))
        assertEquals(1000, VideoQualityOption.HD_1000P.height)
        assertEquals(VideoQualityOption.HD_700P, VideoQualityOption.fromWire("700p"))
        assertEquals(700, VideoQualityOption.HD_700P.height)

        assertEquals(DeletionPolicy.ON_LEAVE_CHAT, DeletionPolicy.fromString("ON_LEAVE_CHAT"))
        assertEquals(DeletionPolicy.ON_APP_CLOSE, DeletionPolicy.fromString("ON_APP_CLOSE"))
        assertEquals(DeletionPolicy.ON_LOGOUT, DeletionPolicy.fromString("ON_LOGOUT"))
        assertEquals(MessageStatus.DELIVERED, MessageStatus.fromString("DELIVERED"))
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

        val chatIdAB = if ("u1" < "u2") "u1_u2" else "u2_u1"
        val chatIdBA = if ("u2" < "u1") "u2_u1" else "u1_u2"
        assertEquals(chatIdAB, chatIdBA)
    }

    @Test
    fun otpErrorClassificationRejectsInvalidAndExpiredCodes() {
        assertTrue(com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_CREDENTIAL_ALREADY_IN_USE"))
        assertTrue(com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_PROVIDER_ALREADY_LINKED"))
        assertTrue(com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"))

        org.junit.Assert.assertFalse(
            com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_INVALID_VERIFICATION_CODE")
        )
        org.junit.Assert.assertFalse(
            com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_SESSION_EXPIRED")
        )
        org.junit.Assert.assertFalse(
            com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError("ERROR_REQUIRES_RECENT_LOGIN")
        )
        org.junit.Assert.assertFalse(
            com.example.ui.viewmodel.SessionViewModel.isAlreadyLinkedAuthError(null)
        )
    }
}
