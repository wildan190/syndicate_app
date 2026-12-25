package com.jetamp.syndicate_app.data

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telephony.TelephonyManager

/**
 * Pemeriksaan status mikrofon berdasarkan informasi dari Android sebelum mulai
 * merekam voice note. Mencegah rekaman "berhasil" tapi menghasilkan audio kosong
 * atau kegagalan MediaRecorder saat mic sedang dipakai proses lain.
 *
 * Sumber sinyal (urut paling deterministik):
 *  1. `AudioManager.mode != MODE_NORMAL` -> sedang panggilan / mode komunikasi suara.
 *  2. `TelephonyManager.callState != IDLE` -> sedang dalam panggilan telepon.
 *  3. `AudioManager.activeRecordingConfigurations` tidak kosong -> ada sesi
 *     rekaman aktif (terlihat penuh pada Android < 10; pada Android >= 10 sistem
 *     membatasi visibilitas ke sesi milik aplikasi sendiri).
 */
object SyndicMicAvailability {

    /** Null berarti mic bebas dipakai; selain itu berisi alasan (untuk peringatan UI). */
    @Suppress("DEPRECATION")
    fun micInUseReason(context: Context): String? {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return null

        if (audioManager.mode != AudioManager.MODE_NORMAL) {
            return "Mic sedang dipakai mode audio lain (panggilan/layanan suara). Tidak bisa merekam voice note."
        }

        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val callState = runCatching { telephony?.callState }.getOrNull()
        if (callState != null && callState != TelephonyManager.CALL_STATE_IDLE) {
            return "Mic sedang dipakai untuk panggilan telepon. Selesaikan panggilan sebelum merekam voice note."
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val active = runCatching { audioManager.activeRecordingConfigurations }.getOrNull()
            if (active != null && active.isNotEmpty()) {
                return "Mic sedang dipakai aplikasi lain. Tutup aplikasi itu sebelum merekam voice note."
            }
        }

        return null
    }
}
