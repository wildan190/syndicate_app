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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ZRamMemoryOptimizer.onTrimMemory(this, level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ZRamMemoryOptimizer.onLowMemory(this)
    }
}
