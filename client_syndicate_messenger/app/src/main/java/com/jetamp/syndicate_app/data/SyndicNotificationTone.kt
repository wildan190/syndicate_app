package com.jetamp.syndicate_app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import com.jetamp.syndicate_app.R

internal object SyndicNotificationTone {
    const val BBM = "bbm"
    const val VERTU = "vertu"
    private const val PREF_NAME = "syndic_prefs"
    private const val PREF_KEY = "notification_tone"

    fun selected(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(PREF_KEY, BBM)
            ?.takeIf { it == VERTU } ?: BBM

    fun setSelected(context: Context, choice: String) {
        val safeChoice = if (choice == VERTU) VERTU else BBM
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_KEY, safeChoice).apply()
        ensureChannel(context, safeChoice)
    }

    fun channelId(choice: String): String =
        // Android notification channel sound is immutable after creation. A
        // versioned ID forces existing installs off channels that inherited
        // the system default sound before the custom tone was configured.
        if (choice == VERTU) "syndic_messages_vertu_v3" else "syndic_messages_bbm_v3"

    fun ensureChannel(context: Context, choice: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val isVertu = choice == VERTU
        val resource = if (isVertu) R.raw.vertu_notification else R.raw.bbm_notification
        val channel = NotificationChannel(
            channelId(choice),
            if (isVertu) "Syndic · Vertu" else "Syndic · BBM",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Nada untuk pesan masuk Syndic"
            setSound(
                Uri.parse("android.resource://${context.packageName}/$resource"),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
