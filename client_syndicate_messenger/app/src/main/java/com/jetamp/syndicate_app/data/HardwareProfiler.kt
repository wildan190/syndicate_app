package com.jetamp.syndicate_app.data

import android.util.Log

/** Device and camera capability report used before enabling an optional native capture path. */
internal object HardwareProfiler {
    private const val TAG = "SyndicHardwareProfiler"
    @Volatile private var cachedReport: String? = null

    init {
        System.loadLibrary("syndic_security")
    }

    @JvmStatic private external fun profileNative(): String

    fun logOnce() {
        if (cachedReport != null) return
        synchronized(this) {
            if (cachedReport != null) return
            val report = runCatching { profileNative() }
                .getOrElse { "{\"error\":\"${it.javaClass.simpleName}: ${it.message.orEmpty()}\"}" }
            cachedReport = report
            report.chunked(3000).forEachIndexed { index, chunk ->
                Log.i(TAG, "part ${index + 1}: $chunk")
            }
        }
    }
}
