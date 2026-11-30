package com.example.crypto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PreparedMediaAttachment(
    val messageType: String,
    val encryptedPayload: EncryptedPayload,
    val mimeType: String,
    val fileName: String,
    val sizeBytes: Long
)

class EncryptedMediaHelper(
    private val context: Context,
    private val cryptoManager: E2eeCryptoManager
) {

    private val secureCacheRoot: File
        get() = File(context.cacheDir, "sathi_secure_media").apply { mkdirs() }

    suspend fun prepareUriForEncryptedSend(
        uri: Uri,
        forcedType: String? = null,
        peerPublicKeyBase64: String,
        chatId: String
    ): Result<PreparedMediaAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val fileName = queryFileName(uri) ?: defaultFileNameForMime(mime)
            val resolvedType = forcedType ?: when {
                mime.startsWith("image/") -> "IMAGE"
                mime.startsWith("video/") -> "VIDEO"
                else -> "DOCUMENT"
            }

            val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to read selected file")

            val processedBytes = if (resolvedType == "IMAGE") {
                compressImageForFirestore(rawBytes)
            } else {
                require(rawBytes.size <= MAX_INLINE_FILE_BYTES) {
                    "File exceeds 500 KB encrypted relay limit (${rawBytes.size / 1024} KB). Please select a smaller video or PDF."
                }
                rawBytes
            }

            val payload = cryptoManager.encryptBytes(processedBytes, peerPublicKeyBase64, chatId)
            PreparedMediaAttachment(
                messageType = resolvedType,
                encryptedPayload = payload,
                mimeType = if (resolvedType == "IMAGE") "image/jpeg" else mime,
                fileName = fileName,
                sizeBytes = processedBytes.size.toLong()
            )
        }
    }

    suspend fun prepareFileForEncryptedSend(
        file: File,
        messageType: String,
        mimeType: String,
        peerPublicKeyBase64: String,
        chatId: String
    ): Result<PreparedMediaAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = file.readBytes()
            val processed = if (messageType == "IMAGE") compressImageForFirestore(rawBytes) else rawBytes
            require(processed.size <= MAX_INLINE_FILE_BYTES) {
                "Media exceeds 500 KB encrypted relay limit."
            }
            val payload = cryptoManager.encryptBytes(processed, peerPublicKeyBase64, chatId)
            PreparedMediaAttachment(
                messageType = messageType,
                encryptedPayload = payload,
                mimeType = mimeType,
                fileName = file.name,
                sizeBytes = processed.size.toLong()
            )
        }
    }

    suspend fun decryptMediaToEphemeralFile(
        chatId: String,
        messageId: String,
        ciphertextBase64: String,
        nonceBase64: String,
        peerPublicKeyBase64: String,
        fileName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        cryptoManager.decryptBytes(ciphertextBase64, nonceBase64, peerPublicKeyBase64, chatId)
            .mapCatching { plainBytes ->
                val chatDir = File(secureCacheRoot, chatId).apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(chatDir, "${messageId}_$safeName")
                outFile.writeBytes(plainBytes)
                outFile
            }
    }

    fun wipeChatMediaCache(chatId: String) {
        runCatching {
            File(secureCacheRoot, chatId).deleteRecursively()
        }
    }

    fun wipeAllMediaCache() {
        runCatching {
            secureCacheRoot.deleteRecursively()
        }
    }

    private fun compressImageForFirestore(raw: ByteArray): ByteArray {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
        var sampleSize = 1
        while (opts.outWidth / sampleSize > 1280 || opts.outHeight / sampleSize > 1280) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts)
            ?: return raw.takeIf { it.size <= MAX_INLINE_FILE_BYTES }
                ?: error("Image too large and could not be decoded")

        var quality = 85
        var outBytes: ByteArray
        do {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            outBytes = baos.toByteArray()
            quality -= 12
        } while (outBytes.size > MAX_INLINE_FILE_BYTES && quality >= 25)
        bitmap.recycle()
        return outBytes
    }

    private fun queryFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }

    private fun defaultFileNameForMime(mime: String): String = when {
        mime.startsWith("image/") -> "photo.jpg"
        mime.startsWith("video/") -> "video.mp4"
        mime == "application/pdf" -> "document.pdf"
        else -> "attachment.bin"
    }

    companion object {
        // Keeps base64 payload safely under Firestore's 1 MiB document size limit
        private const val MAX_INLINE_FILE_BYTES = 500 * 1024
    }
}
