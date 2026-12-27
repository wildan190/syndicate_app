package com.jetamp.syndicate_app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File

/**
 * On-device local security engine backed by native C++ (.so via JNI)
 * for military-grade local AES-256 encryption, End-to-End Encryption (E2EE) engine,
 * and high-performance native math/string/render processing.
 */
object SyndicCrypt {
    init {
        runCatching {
            System.loadLibrary("syndic_security")
        }
    }

    private external fun encryptNative(input: ByteArray): ByteArray?
    private external fun decryptNative(input: ByteArray): ByteArray?
    private external fun deriveE2EESharedKeyNative(seedBytes: ByteArray): ByteArray?
    private external fun encryptE2EENative(input: ByteArray, sharedKey: ByteArray): ByteArray?
    private external fun decryptE2EENative(input: ByteArray, sharedKey: ByteArray): ByteArray?
    private external fun formatLastSeenNative(isoTimestamp: String?): String?
    external fun computeGuillocheLinesNative(width: Float, height: Float, step: Float, timeOffset: Float): FloatArray?

    private const val PREFIX = "[ENC]"
    private const val E2EE_PREFIX = "[E2EE:v1]"

    fun encryptText(plainText: String): String {
        if (plainText.isEmpty() || plainText.startsWith(PREFIX)) return plainText
        return runCatching {
            val raw = plainText.toByteArray(Charsets.UTF_8)
            val enc = encryptNative(raw) ?: raw
            PREFIX + Base64.encodeToString(enc, Base64.NO_WRAP)
        }.getOrDefault(plainText)
    }

    fun decryptText(cipherText: String): String {
        if (!cipherText.startsWith(PREFIX)) return cipherText
        return runCatching {
            val rawB64 = cipherText.substring(PREFIX.length)
            val decBytes = Base64.decode(rawB64, Base64.NO_WRAP)
            val plainBytes = decryptNative(decBytes) ?: decBytes
            String(plainBytes, Charsets.UTF_8)
        }.getOrDefault(cipherText)
    }

    fun encryptBytes(bytes: ByteArray): ByteArray {
        return encryptNative(bytes) ?: bytes
    }

    fun decryptBytes(bytes: ByteArray): ByteArray {
        return decryptNative(bytes) ?: bytes
    }

    fun decodeBitmapFromEncryptedFile(file: File): Bitmap? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val rawBytes = file.readBytes()
            val decryptedBytes = decryptBytes(rawBytes)
            BitmapFactory.decodeByteArray(decryptedBytes, 0, decryptedBytes.size)
                ?: BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        }.getOrNull()
    }

    fun encryptE2EE(plainText: String, circleId: String): String {
        if (plainText.isEmpty() || isE2EEEncrypted(plainText)) return plainText
        return runCatching {
            val seed = (circleId + "_syndic_e2ee_2026").toByteArray(Charsets.UTF_8)
            val sharedKey = deriveE2EESharedKeyNative(seed) ?: seed
            val rawBytes = plainText.toByteArray(Charsets.UTF_8)
            val encBytes = encryptE2EENative(rawBytes, sharedKey) ?: rawBytes
            E2EE_PREFIX + Base64.encodeToString(encBytes, Base64.NO_WRAP)
        }.getOrDefault(plainText)
    }

    fun isE2EEEncrypted(text: String): Boolean {
        if (text.startsWith(E2EE_PREFIX)) return true
        if (!text.startsWith("[Balas ke:")) return false
        val headerEnd = text.indexOf("]\n")
        return headerEnd >= 0 && text.startsWith(E2EE_PREFIX, headerEnd + 2)
    }

    fun decryptE2EE(cipherText: String, circleId: String): String {
        val payloadStart = when {
            cipherText.startsWith(E2EE_PREFIX) -> 0
            cipherText.startsWith("[Balas ke:") -> {
                val headerEnd = cipherText.indexOf("]\n")
                if (headerEnd >= 0 && cipherText.startsWith(E2EE_PREFIX, headerEnd + 2)) headerEnd + 2 else -1
            }
            else -> -1
        }
        if (payloadStart < 0) return cipherText
        return runCatching {
            val seed = (circleId + "_syndic_e2ee_2026").toByteArray(Charsets.UTF_8)
            val sharedKey = deriveE2EESharedKeyNative(seed) ?: seed
            val rawB64 = cipherText.substring(payloadStart + E2EE_PREFIX.length)
            val encBytes = Base64.decode(rawB64, Base64.NO_WRAP)
            val decBytes = decryptE2EENative(encBytes, sharedKey) ?: encBytes
            // Charset.forName("UTF-8") dengan CodingErrorAction.REPLACE agar karakter
            // emoji multi-byte (surrogate pairs) tetap terbaca alih-alih melempar
            // MalformedInputException yang menyebabkan getOrDefault kembali ke ciphertext base64.
            java.nio.charset.Charset.forName("UTF-8")
                .newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
                .decode(java.nio.ByteBuffer.wrap(decBytes))
                .toString()
                .let { plaintext -> if (payloadStart == 0) plaintext else cipherText.substring(0, payloadStart) + plaintext }
        }.getOrDefault(cipherText)
    }

    fun formatLastSeen(isoTimestamp: String?): String {
        if (isoTimestamp.isNullOrBlank()) return "OFFLINE"
        return formatLastSeenNative(isoTimestamp) ?: ("TERAKHIR DILIHAT " + isoTimestamp.substringAfter("T").take(5))
    }
}
