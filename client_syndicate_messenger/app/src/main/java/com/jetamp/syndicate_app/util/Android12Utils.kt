package com.jetamp.syndicate_app.util

import android.app.PendingIntent
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C

/**
 * Utility & Extension helpers khusus untuk kapabilitas API Android 12 (API Level 31 / 32)
 * dengan jaminan fallback penuh & backward compatibility untuk Android 11 (API Level 30).
 */
object Android12Utils {

    /**
     * Memeriksa apakah perangkat berjalan di Android 12 (API 31 / S) atau lebih tinggi.
     */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    fun isAndroid12OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S_V2)
    fun isAndroid17OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= 37
    }

    /**
     * Memeriksa apakah perangkat berjalan di Android 12L (API 32 / S_V2) atau lebih tinggi.
     */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S_V2)
    fun isAndroid12LOrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2
    }

    /**
     * Mengembalikan flag [PendingIntent] yang aman untuk Android 12+ (memerlukan FLAG_IMMUTABLE/MUTABLE).
     */
    fun getPendingIntentFlags(mutable: Boolean = false, extraFlags: Int = 0): Int {
        val mutabilityFlag = if (mutable) {
            if (isAndroid12OrHigher()) PendingIntent.FLAG_MUTABLE else 0
        } else {
            PendingIntent.FLAG_IMMUTABLE
        }
        return extraFlags or mutabilityFlag
    }

    /**
     * Mengirimkan efek getaran/haptik menggunakan API [VibratorManager] Android 12 (API 31+),
     * dengan fallback otomatis ke sistem [Vibrator] pada Android 11 (API 30).
     */
    fun triggerHapticFeedback(
        context: Context,
        pattern: LongArray = longArrayOf(0, 120, 80, 180),
        repeat: Int = -1
    ) {
        runCatching {
            val vibrator = if (isAndroid12OrHigher()) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                mgr.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, repeat))
        }
    }

    /**
     * Mengambil objek [Spatializer] sistem pada **Android 12L (API 32)** ke atas,
     * atau null bila tidak tersedia pada versi Android/perangkat ini.
     */
    @RequiresApi(Build.VERSION_CODES.S_V2)
    fun getSpatializer(context: Context): Spatializer? =
        context.getSystemService(AudioManager::class.java)?.spatializer

    /**
     * Memeriksa apakah **Spatializer API** (Android 12L / API 32+) tersedia & aktif.
     * Selalu false di bawah API 32 sehingga pemutaran otomatis turun ke stereo biasa.
     */
    fun isSpatializerAvailable(context: Context): Boolean {
        if (!isAndroid12LOrHigher()) return false
        return runCatching { getSpatializer(context)?.isAvailable == true }.getOrDefault(false)
    }

    /**
     * Membangun [AudioAttributes] (Media3) untuk pemutaran voice note dengan dukungan
     * **Spatializer API Android 12L (API 32+)**.
     *
     * Bila perangkat Android 12L+ dan spatializer tersedia, atribut diberi
     * [android.media.AudioAttributes.SPATIALIZATION_BEHAVIOR_AUTO] sehingga sistem boleh
     * merender suara secara spasial pada headphone yang mendukung. Di bawah API 32 atau
     * saat spatializer tak tersedia, otomatis turun ke pemutaran stereo biasa.
     */
    fun buildVoiceAudioAttributes(
        context: Context,
        usage: Int = C.USAGE_MEDIA,
        contentType: Int = C.AUDIO_CONTENT_TYPE_SPEECH
    ): AudioAttributes {
        val builder = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(contentType)
        if (isSpatializerAvailable(context)) {
            builder.setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
        }
        return builder.build()
    }
}

/**
 * Modifier khusus Jetpack Compose untuk efek blur GPU hardware-accelerated Android 12 ([RenderEffect.createBlurEffect]).
 * Fallback secara aman (tanpa crash atau visual glitch) di Android 11 (API 30).
 */
fun Modifier.android12Blur(radiusX: Float = 20f, radiusY: Float = 20f): Modifier = this.then(
    if (Android12Utils.isAndroid12OrHigher()) {
        Modifier.graphicsLayer {
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            renderEffect = RenderEffect.createBlurEffect(
                radiusX,
                radiusY,
                Shader.TileMode.CLAMP
            ).asComposeRenderEffect()
        }
    } else {
        Modifier
    }
)
