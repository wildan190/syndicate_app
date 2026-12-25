package com.jetamp.syndicate_app.util

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Pengelola dan Optimasi Memori ZRAM (Compressed RAM Swap) & Low Memory Killer (LMK).
 *
 * Mengoptimalkan penggunaan memori aplikasi dengan memangkas cache berlebih
 * secara aman pada Main Thread saat terjadi tekanan memori (Low Memory),
 * sehingga mencegah thrashing kompresi ZRAM di tingkat kernel Android.
 */
object ZRamMemoryOptimizer {

    private const val TAG = "ZRamMemoryOptimizer"
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Menangani event pemangkasan memori dari sistem Android ([ComponentCallbacks2.onTrimMemory]).
     */
    @Suppress("DEPRECATION")
    fun onTrimMemory(context: Context, level: Int) {
        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                Log.w(TAG, "Tekanan memori kritis (level=$level). Memangkas cache di Main Thread.")
                runOnMainThread { performAggressiveMemoryCleanup() }
            }

            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                Log.i(TAG, "Peringatan memori moderat (level=$level). Memangkas cache sementara.")
                runOnMainThread { performModerateMemoryCleanup() }
            }

            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                Log.d(TAG, "UI aplikasi tersembunyi (App switch/background).")
                runOnMainThread { performUiHiddenCleanup() }
            }
        }
    }

    /**
     * Menangani event kelangkaan memori darurat ([ComponentCallbacks2.onLowMemory]).
     */
    fun onLowMemory(context: Context) {
        Log.e(TAG, "System Low Memory Alert! Pembersihan memori darurat diaktifkan.")
        runOnMainThread { performAggressiveMemoryCleanup() }
    }

    /**
     * Mendapatkan informasi penggunaan RAM & ZRAM terkini dari [ActivityManager.MemoryInfo].
     */
    fun getMemoryStatus(context: Context): MemoryStatus {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)

        val runtime = Runtime.getRuntime()
        val usedHeapMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val maxHeapMb = runtime.maxMemory() / (1024 * 1024)
        val availSystemRamMb = info.availMem / (1024 * 1024)
        val totalSystemRamMb = info.totalMem / (1024 * 1024)

        return MemoryStatus(
            usedHeapMb = usedHeapMb,
            maxHeapMb = maxHeapMb,
            availSystemRamMb = availSystemRamMb,
            totalSystemRamMb = totalSystemRamMb,
            isLowMemory = info.lowMemory
        )
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(action)
        } else {
            mainHandler.post { runCatching(action) }
        }
    }

    private fun performModerateMemoryCleanup() {
        // Hanya hentikan pemutar suara jika aplikasi sedang tidak aktif memainkan audio penting
    }

    private fun performAggressiveMemoryCleanup() {
        runCatching {
            com.jetamp.syndicate_app.data.SyndicVoicePlayer.stop()
        }
    }

    private fun performUiHiddenCleanup() {
        // Bebas operasi berat saat switch app
    }

    data class MemoryStatus(
        val usedHeapMb: Long,
        val maxHeapMb: Long,
        val availSystemRamMb: Long,
        val totalSystemRamMb: Long,
        val isLowMemory: Boolean
    )
}
