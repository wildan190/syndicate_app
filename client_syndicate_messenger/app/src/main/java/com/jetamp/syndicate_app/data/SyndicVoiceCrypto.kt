package com.jetamp.syndicate_app.data

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * E2EE voice note: AES-256-GCM per-file dengan kunci & IV acak.
 *
 * Portabel lintas platform (kontrak yang sama dipakai klien iOS/CryptoKit):
 *  - Algoritma `AES/GCM/NoPadding`, kunci 256-bit (32 byte), IV 12 byte, tag 128-bit.
 *  - Output blob = ciphertext || tag, disimpan apa adanya (server tak bisa mendekripsi).
 *  - Kunci & IV dikirim Base64 (NO_WRAP) di metadata pesan.
 */
object SyndicVoiceCrypto {
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    data class Encrypted(val bytes: ByteArray, val keyBase64: String, val ivBase64: String)

    fun encrypt(plain: ByteArray): Encrypted {
        val key = ByteArray(KEY_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val out = cipher.doFinal(plain)
        return Encrypted(
            bytes = out,
            keyBase64 = Base64.encodeToString(key, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    fun decrypt(cipherBytes: ByteArray, keyBase64: String, ivBase64: String): ByteArray {
        val key = Base64.decode(keyBase64, Base64.NO_WRAP)
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(cipherBytes)
    }
}
