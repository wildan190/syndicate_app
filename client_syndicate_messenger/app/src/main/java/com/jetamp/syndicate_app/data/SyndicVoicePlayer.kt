package com.jetamp.syndicate_app.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.jetamp.syndicate_app.util.Android12Utils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Pemutar voice note berbasis ExoPlayer (Media3).
 *
 * Hanya satu voice note diputar pada satu waktu. UI bubble mengamati
 * [playingMessageId] (id pesan yang **sedang berbunyi**), [currentMessageId]
 * (id pesan yang **dimuat**, tetap terisi saat jeda agar progres tetap tampil),
 * dan [positionMs] untuk merender tombol play/pause serta progres waveform.
 */
object SyndicVoicePlayer {

    private var player: ExoPlayer? = null
    private var currentId: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private val _playingMessageId = MutableStateFlow<String?>(null)
    val playingMessageId: StateFlow<String?> = _playingMessageId

    /** Id pesan yang sedang dimuat (berbunyi atau terjeda). Null saat berhenti. */
    private val _currentMessageId = MutableStateFlow<String?>(null)
    val currentMessageId: StateFlow<String?> = _currentMessageId

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            _positionMs.value = p.currentPosition.coerceAtLeast(0L)
            // Tetap berjalan selama buffering: tepat setelah play() state-nya belum
            // "isPlaying", sehingga ticker lama berhenti sendiri dan progres tidak
            // bergerak sampai user menjeda/memutar ulang.
            val active = p.isPlaying || p.playbackState == Player.STATE_BUFFERING
            if (active) handler.postDelayed(this, TICK_MS)
        }
    }

    /** Putar / jeda voice note. Bila id sama dengan yang sedang dimuat, hanya toggle. */
    fun play(context: Context, messageId: String, file: File) {
        val existing = player
        if (existing != null && currentId == messageId) {
            if (existing.isPlaying) {
                existing.pause()
                _positionMs.value = existing.currentPosition.coerceAtLeast(0L)
                _playingMessageId.value = null
            } else {
                existing.play()
                _playingMessageId.value = messageId
                handler.removeCallbacks(ticker)
                handler.post(ticker)
            }
            return
        }

        stop()
        val p = ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(Android12Utils.buildVoiceAudioAttributes(context), /* handleAudioFocus = */ true)
            .build()
        player = p
        currentId = messageId
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) stop()
            }
        })
        p.prepare()
        p.play()
        _playingMessageId.value = messageId
        _currentMessageId.value = messageId
        _positionMs.value = 0L
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    /**
     * Geser posisi putar (scrub) ke [ms]. Hanya berlaku bila ada pesan yang sedang
     * dimuat; nilai posisi langsung dipublikasikan agar waveform ikut bergeser.
     */
    fun seekTo(ms: Long) {
        val p = player ?: return
        val duration = p.duration
        val target = if (duration > 0L) ms.coerceIn(0L, duration) else ms.coerceAtLeast(0L)
        p.seekTo(target)
        _positionMs.value = target
    }

    fun stop() {
        handler.removeCallbacks(ticker)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        currentId = null
        _playingMessageId.value = null
        _currentMessageId.value = null
        _positionMs.value = 0L
    }

    /**
     * Atribut audio untuk ExoPlayer dibangun melalui [Android12Utils.buildVoiceAudioAttributes],
     * sehingga pada **Android 12L (API 32)** ke atas otomatis mengaktifkan **Spatializer API**
     * (bila perangkat mendukung) dan turun ke stereo biasa di bawahnya.
     */

    private const val TICK_MS = 120L
}
