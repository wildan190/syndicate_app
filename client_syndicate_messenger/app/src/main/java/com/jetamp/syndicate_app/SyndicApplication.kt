package com.jetamp.syndicate_app

import android.app.Application
import com.jetamp.syndicate_app.util.ZRamMemoryOptimizer

/**
 * Kelas [Application] utama untuk Syndicate App.
 *
 * Mengelola lifecycle aplikasi serta menangani event pemangkasan memori (onTrimMemory)
 * untuk menjaga konsumsi RAM & performa kompresi ZRAM tetap optimal tanpa gangguan thread.
 */
class SyndicApplication : Application() {

    override fun onCreate() {
        super.onCreate()
    }

    @Suppress("MissingSuperCall")
    override fun onTrimMemory(level: Int) {
        ZRamMemoryOptimizer.onTrimMemory(this, level)
    }

    @Suppress("MissingSuperCall")
    override fun onLowMemory() {
        ZRamMemoryOptimizer.onLowMemory(this)
    }
}
