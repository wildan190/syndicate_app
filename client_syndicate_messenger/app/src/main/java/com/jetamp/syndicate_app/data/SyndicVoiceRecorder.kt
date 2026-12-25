package com.jetamp.syndicate_app.data

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Perekam voice note.
 *
 * Format: **Opus dalam kontainer OGG** (`audio/ogg`) sebagai pilihan utama karena
 * jernih di bitrate rendah (WhatsApp/Telegram/Signal). Bila encoder Opus tidak
 * tersedia di perangkat, otomatis jatuh ke **AAC dalam MP4** (`audio/mp4`) yang
 * didukung native di semua perangkat.
 *
 * Waveform: saat merekam, amplitudo (`MediaRecorder.maxAmplitude`) disampel setiap
 * ~80 ms, lalu di-downsample menjadi 40 titik (0..100) sehingga grafik gelombang
 * ala iMessage/Telegram bisa dirender tanpa memproses ulang audio.
 */
class SyndicVoiceRecorder(private val context: Context) {

    data class Recording(
        val file: File,
        val mimeType: String,
        val durationMs: Int,
        val waveform: List<Int>,
        val sizeBytes: Long
    )

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var mimeType: String = MIME_OGG
    private var startedAtMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val samples = mutableListOf<Int>()

    /** Amplitudo terakhir (0..100) untuk menampilkan waveform live di composer. */
    @Volatile
    var liveAmplitude: Int = 0
        private set

    private val sampler = object : Runnable {
        override fun run() {
            val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            samples.add(amp)
            liveAmplitude = toPercent(amp)
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    val isRecording: Boolean get() = recorder != null

    fun elapsedMs(): Int =
        if (recorder == null) 0 else (System.currentTimeMillis() - startedAtMs).toInt().coerceAtLeast(0)

    /** Mulai merekam. Mengembalikan false bila mic tidak bisa dipakai. */
    fun start(): Boolean {
        if (recorder != null) return true
        if (runCatching {
                startWith(
                    MediaRecorder.OutputFormat.OGG,
                    MediaRecorder.AudioEncoder.OPUS,
                    MIME_OGG,
                    ".ogg"
                )
            }.isSuccess
        ) {
            return true
        }
        return runCatching {
            startWith(
                MediaRecorder.OutputFormat.MPEG_4,
                MediaRecorder.AudioEncoder.AAC,
                MIME_MP4,
                ".m4a"
            )
        }.getOrDefault(false)
    }

    /** Hentikan & kembalikan hasil rekaman, atau null bila gagal/kosong. */
    fun stop(): Recording? {
        val rec = recorder ?: return null
        handler.removeCallbacks(sampler)
        val durationMs = elapsedMs()
        val file = outputFile
        val mime = mimeType
        recorder = null
        outputFile = null

        val stopped = runCatching { rec.stop() }.isSuccess
        runCatching { rec.release() }

        if (!stopped || file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            liveAmplitude = 0
            return null
        }
        liveAmplitude = 0
        return Recording(
            file = file,
            mimeType = mime,
            durationMs = durationMs,
            waveform = buildWaveform(),
            sizeBytes = file.length()
        )
    }

    /** Batalkan rekaman & hapus file sementara. */
    fun cancel() {
        val rec = recorder ?: return
        handler.removeCallbacks(sampler)
        recorder = null
        runCatching { rec.stop() }
        runCatching { rec.release() }
        outputFile?.delete()
        outputFile = null
        samples.clear()
        liveAmplitude = 0
    }

    // ------------------------------------------------------------------

    private fun startWith(outputFormat: Int, encoder: Int, mime: String, ext: String): Boolean {
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}$ext")
        val rec = createRecorder()
        try {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(outputFormat)
            rec.setAudioEncoder(encoder)

            // Konfigurasi codec untuk kualitas HD tapi hemat ukuran.
            // OPUS (utama): full-band 48 kHz mono @ 32 kbps ≈ 240 KB/menit — jernih
            //   untuk suara manusia (standar WhatsApp/Telegram/Signal).
            // AAC (fallback): 48 kHz mono @ 64 kbps ≈ 480 KB/menit — native di semua HP.
            // Tiap parameter dibungkus runCatching agar perangkat yang tidak mendukung
            // nilai tertentu tetap merekam dengan default, bukan gagal total.
            val isOpus = encoder == MediaRecorder.AudioEncoder.OPUS
            runCatching { rec.setAudioChannels(1) }
            runCatching { rec.setAudioSamplingRate(48_000) }
            runCatching { rec.setAudioEncodingBitRate(if (isOpus) OPUS_BITRATE else AAC_BITRATE) }

            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
        } catch (t: Throwable) {
            runCatching { rec.release() }
            file.delete()
            throw t
        }

        recorder = rec
        outputFile = file
        mimeType = mime
        startedAtMs = System.currentTimeMillis()
        samples.clear()
        liveAmplitude = 0
        handler.postDelayed(sampler, SAMPLE_INTERVAL_MS)
        return true
    }

    private fun createRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

    /** Downsample sampel mentah menjadi [WAVEFORM_POINTS] titik (0..100). */
    private fun buildWaveform(): List<Int> {
        val data = samples.toList()
        if (data.isEmpty()) return emptyList()
        if (data.size <= WAVEFORM_POINTS) return data.map { toPercent(it) }

        val bucketSize = data.size.toFloat() / WAVEFORM_POINTS
        return (0 until WAVEFORM_POINTS).map { i ->
            val start = (i * bucketSize).toInt().coerceIn(0, data.size - 1)
            val end = ((i + 1) * bucketSize).toInt().coerceIn(start + 1, data.size)
            val peak = data.subList(start, end).maxOrNull() ?: 0
            toPercent(peak)
        }
    }

    /** Amplitudo PCM (0..32767) -> persentase 0..100 dengan kurva perseptual (sqrt). */
    private fun toPercent(amplitude: Int): Int {
        val norm = (amplitude / 32767f).coerceIn(0f, 1f)
        return (Math.sqrt(norm.toDouble()) * 100).toInt().coerceIn(0, 100)
    }

    private companion object {
        const val MIME_OGG = "audio/ogg"
        const val MIME_MP4 = "audio/mp4"
        const val SAMPLE_INTERVAL_MS = 80L
        const val WAVEFORM_POINTS = 40
        /** Opus mono 32 kbps ≈ 240 KB/menit (jernih/HD untuk suara). */
        const val OPUS_BITRATE = 32_000
        /** AAC mono 64 kbps ≈ 480 KB/menit (fallback). */
        const val AAC_BITRATE = 64_000
    }
}
