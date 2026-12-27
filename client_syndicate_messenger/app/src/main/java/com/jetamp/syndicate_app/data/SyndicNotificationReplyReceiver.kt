package com.jetamp.syndicate_app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SyndicNotificationReplyReceiver : BroadcastReceiver() {
    companion object {
        const val KEY_TEXT_REPLY = "syndic_notification_reply"
        const val EXTRA_TITLE = "notification_title"
        const val EXTRA_SENDER_NAME = "notification_sender_name"
        const val EXTRA_ROOM_TYPE = "notification_room_type"
        const val EXTRA_ROOM_ID = "notification_room_id"
        private const val TAG = "SyndicFCM"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_TEXT_REPLY)
            ?.toString()
            ?.trim()
            .orEmpty()
        val roomType = intent.getStringExtra(EXTRA_ROOM_TYPE).orEmpty()
        val roomId = intent.getStringExtra(EXTRA_ROOM_ID).orEmpty()
        if (reply.isBlank() || roomId.isBlank() || roomType !in setOf("direct", "circle")) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val api = SyndicApiClient(context.applicationContext)
                if (api.token.isNullOrBlank()) {
                    Log.w(TAG, "Quick reply skipped: no active session")
                    return@launch
                }

                val encryptedReply = SyndicCrypt.encryptE2EE(reply, roomId)
                api.sendMessage(roomType, roomId, encryptedReply)
                    .onSuccess {
                        // Update the active MessagingStyle notification in
                        // place. Cancelling it makes SystemUI tear down the
                        // expanded conversation while the inline reply panel
                        // is open, which causes visible notification-shade
                        // jank on some Samsung builds.
                        postMessageNotification(
                            context = context,
                            title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Pesan" },
                            messageBody = reply,
                            senderName = "Anda",
                            roomType = roomType,
                            roomId = roomId,
                            messageId = "quick_reply_${System.currentTimeMillis()}"
                        )
                        Log.i(TAG, "Quick reply sent roomType=$roomType")
                    }
                    .onFailure { error ->
                        Log.w(TAG, "Quick reply failed: ${error.message ?: error.javaClass.simpleName}")
                        postMessageNotification(
                            context = context,
                            title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Pesan baru" },
                            messageBody = "Balasan belum terkirim. Ketuk untuk membuka chat.",
                            senderName = intent.getStringExtra(EXTRA_SENDER_NAME).orEmpty().ifBlank { "Seseorang" },
                            roomType = roomType,
                            roomId = roomId
                        )
                    }
            } catch (error: Exception) {
                Log.e(TAG, "Quick reply crashed: ${error.javaClass.simpleName}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
