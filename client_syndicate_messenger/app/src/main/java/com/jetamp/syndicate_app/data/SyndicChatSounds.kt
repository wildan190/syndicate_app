package com.jetamp.syndicate_app.data

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.jetamp.syndicate_app.R

/** Short in-chat effects; notification channel tones are handled separately by Android. */
internal object SyndicChatSounds {
    private var pool: SoundPool? = null
    private var incomingSound = 0
    private var outgoingSound = 0
    private val loaded = mutableSetOf<Int>()
    private val pending = mutableListOf<Int>()

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (pool != null) return
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val soundPool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(audioAttributes)
            .build()
        pool = soundPool
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                val readyToPlay = synchronized(this) {
                    loaded += sampleId
                    pending.filter { it == sampleId }.also { pending.removeAll(it.toSet()) }
                }
                readyToPlay.forEach { soundPool.play(it, 0.55f, 0.55f, 1, 0, 1f) }
            }
        }
        incomingSound = soundPool.load(context.applicationContext, R.raw.iphone_message_swoosh, 1)
        outgoingSound = soundPool.load(context.applicationContext, R.raw.bubble_pop, 1)
    }

    fun playIncoming(context: Context) = play(context) { incomingSound }

    fun playOutgoing(context: Context) = play(context) { outgoingSound }

    private fun play(context: Context, sample: () -> Int) {
        ensureLoaded(context)
        val soundPool = pool ?: return
        val soundId = sample()
        synchronized(this) {
            if (soundId == 0) return
            if (soundId in loaded) soundPool.play(soundId, 0.55f, 0.55f, 1, 0, 1f)
            else pending += soundId
        }
    }
}
