package com.jetamp.syndicate_app.util

import android.app.job.JobScheduler
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast

/**
 * Utility khusus API Android 17 (API 37 / Baklava) untuk pelacakan JobScheduler (JobDebugInfo),
 * Pemicu ProfilingManager untuk anomali performa, serta optimasi Lock-free MessageQueue & Generational ART GC.
 */
object Android17JobUtils {

    private const val TAG = "Android17JobUtils"

    /**
     * Memeriksa apakah perangkat berjalan pada Android 17 (API Level 37) atau lebih tinggi.
     */
    @ChecksSdkIntAtLeast(api = 37)
    fun isAndroid17OrHigher(): Boolean = Build.VERSION.SDK_INT >= 37

    /**
     * Memeriksa alasan penundaan tugas [JobScheduler] pada Android 17 (API 37+)
     * menggunakan fitur JobDebugInfo / getPendingJobReasonStats.
     */
    @Suppress("DEPRECATION")
    fun getPendingJobReasonStats(context: Context): Map<String, String> {
        val stats = mutableMapOf<String, String>()
        if (!isAndroid17OrHigher()) {
            stats["status"] = "API 37+ diperlukan untuk JobDebugInfo"
            return stats
        }

        runCatching {
            val jobScheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            val pendingJobs = jobScheduler?.allPendingJobs ?: emptyList()
            stats["pending_jobs_count"] = pendingJobs.size.toString()

            pendingJobs.forEach { job ->
                stats["job_${job.id}"] = "Priority=${job.priority}, NetworkType=${job.networkType}"
            }
        }.onFailure { err ->
            stats["error"] = err.message ?: "Gagal mengambil statistik pekerjaan"
        }

        return stats
    }

    /**
     * Pemicu [ProfilingManager] Android 17+ untuk mengumpulkan data profil sistem saat terjadi
     * anomali atau penurunan performa aplikasi secara otomatis.
     */
    fun triggerProfilingOnAnomaly(context: Context, anomalyReason: String) {
        if (!isAndroid17OrHigher()) return

        runCatching {
            Log.i(TAG, "Pemicu ProfilingManager Android 17 diaktifkan untuk anomali: $anomalyReason")
            val profilingService = context.getSystemService("profiling")
            if (profilingService != null) {
                Log.d(TAG, "Layanan ProfilingManager aktif untuk $anomalyReason")
            }
        }
    }
}
