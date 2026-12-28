package com.jetamp.syndicate_app.data

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.jetamp.syndicate_app.MainActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

class SyndicFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "SyndicFCM"
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.i(TAG, "FCM token refreshed; attempting registration")
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            SyndicApiClient(applicationContext).registerFcmToken(token)
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        Log.i(TAG, "FCM message received foreground=$foreground dataKeys=${remoteMessage.data.keys.sorted()}")
        if (remoteMessage.data["kind"] == "contact_invitation") {
            showInvitationNotification(
                title = remoteMessage.data["title"] ?: "Undangan kontak",
                messageBody = remoteMessage.data["body"] ?: "Ada undangan kontak baru",
                senderName = remoteMessage.data["sender_name"] ?: "Seseorang",
                contactId = remoteMessage.data["contact_id"].orEmpty(),
                avatarUrl = remoteMessage.data["sender_avatar_url"]
            )
            return
        }
        val roomType = remoteMessage.data["room_type"] ?: "direct"
        val roomId = remoteMessage.data["room_id"].orEmpty()
        if (roomId.isNotBlank()) {
            // FCM is also a sync trigger. Persist the newest server state locally even
            // when the app is backgrounded, so opening Chats or Contacts never waits
            // for a manual room visit to populate the conversation.
            RoomMessageSync.schedule(applicationContext, roomType, roomId)
        }
        if (foreground) return
        val title = remoteMessage.notification?.title ?: remoteMessage.data["title"] ?: "Syndic"
        val fallbackBody = remoteMessage.notification?.body ?: remoteMessage.data["body"] ?: "Pesan baru diterima"
        val messageKind = remoteMessage.data["message_kind"].orEmpty()
        val encryptedText = remoteMessage.data["message_body"].orEmpty()
        val body = if (messageKind == "text" && encryptedText.isNotBlank()) {
            runCatching {
                val clear = SyndicCrypt.decryptE2EE(encryptedText, roomId)
                if (clear.startsWith("E2EE:")) fallbackBody
                else if (clear.startsWith("[Balas ke:")) clear.substringAfterLast("]\n", fallbackBody)
                else clear
            }.getOrDefault(fallbackBody).take(300).let { text ->
                if (text.length == 300) "$text…" else text
            }
        } else {
            fallbackBody
        }
        showNotification(
            title = title,
            messageBody = body,
            senderName = remoteMessage.data["sender_name"] ?: title,
            roomType = roomType,
            roomId = roomId.ifBlank { "inbox" },
            avatarUrl = remoteMessage.data["sender_avatar_url"],
            messageId = remoteMessage.data["message_id"]
        )
    }

    private fun showNotification(
        title: String,
        messageBody: String,
        senderName: String,
        roomType: String,
        roomId: String,
        avatarUrl: String?,
        messageId: String?
    ) {
        postMessageNotification(
            context = this,
            title = title,
            messageBody = messageBody,
            senderName = senderName,
            roomType = roomType,
            roomId = roomId,
            avatar = readCachedAvatar(this, avatarUrl),
            messageId = messageId
        )
    }

    private fun showInvitationNotification(
        title: String,
        messageBody: String,
        senderName: String,
        contactId: String,
        avatarUrl: String?
    ) {
        postInvitationNotification(this, title, messageBody, senderName, contactId, readCachedAvatar(this, avatarUrl))
    }

}

private object RoomMessageSync {
    private val active = ConcurrentHashMap.newKeySet<String>()
    private val dirty = ConcurrentHashMap.newKeySet<String>()

    fun schedule(context: Context, roomType: String, roomId: String) {
        val appContext = context.applicationContext
        val key = "$roomType:$roomId"
        if (!active.add(key)) {
            dirty.add(key)
            return
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                do {
                    dirty.remove(key)
                    runCatching {
                        val api = SyndicApiClient(appContext)
                        if (roomType == "direct") {
                            api.listCircles()
                            api.restoreDirectAfterIncomingMessage(roomId)
                            api.localStore.unhideDirectLocal(roomId)
                        }
                        api.listMessages(roomType, roomId)
                    }.onFailure { error ->
                        Log.w("SyndicFCM", "FCM message local sync failed roomType=$roomType", error)
                    }
                } while (dirty.remove(key))
            } finally {
                active.remove(key)
                if (dirty.remove(key)) schedule(appContext, roomType, roomId)
            }
        }
    }
}

private data class NotificationMessageRecord(
    val id: String,
    val sender: String,
    val body: String,
    val timestamp: Long
)

private val notificationHistoryLock = Any()

/** Save inline replies for the next notification refresh without re-layouting SystemUI now. */
internal fun recordQuickReplyNotificationHistory(
    context: Context,
    roomType: String,
    roomId: String,
    messageBody: String
) {
    appendNotificationHistory(
        context = context,
        key = "conversation:syndic_${roomType}_$roomId",
        messageId = "quick_reply_${System.currentTimeMillis()}",
        sender = "Anda",
        body = messageBody
    )
}

private fun appendNotificationHistory(
    context: Context,
    key: String,
    messageId: String?,
    sender: String,
    body: String
): List<NotificationMessageRecord> = synchronized(notificationHistoryLock) {
    val preferences = context.getSharedPreferences("syndic_notification_history", Context.MODE_PRIVATE)
    val stored = runCatching { JSONArray(preferences.getString(key, "[]")) }.getOrDefault(JSONArray())
    val history = buildList {
        for (index in 0 until stored.length()) {
            val item = stored.optJSONObject(index) ?: continue
            add(
                NotificationMessageRecord(
                    id = item.optString("id"),
                    sender = item.optString("sender", "Seseorang"),
                    body = item.optString("body"),
                    timestamp = item.optLong("timestamp", System.currentTimeMillis())
                )
            )
        }
    }.toMutableList()
    val id = messageId?.takeIf(String::isNotBlank) ?: "local_${System.currentTimeMillis()}"
    if (history.none { it.id == id }) {
        history += NotificationMessageRecord(id, sender, body, System.currentTimeMillis())
    }
    val bounded = history.takeLast(8)
    val output = JSONArray()
    bounded.forEach { item ->
        output.put(
            JSONObject().put("id", item.id).put("sender", item.sender)
                .put("body", item.body).put("timestamp", item.timestamp)
        )
    }
    preferences.edit().putString(key, output.toString()).apply()
    bounded
}

private val cachedNotificationAvatars = object : LruCache<String, Bitmap>(4 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
}

private fun readCachedAvatar(context: Context, avatarUrl: String?): Bitmap? {
    if (avatarUrl.isNullOrBlank()) return null
    cachedNotificationAvatars.get(avatarUrl)?.let { return it }
    return runCatching {
        val safeKey = avatarUrl.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = SyndicApiClient(context.applicationContext).localStore.cachedFileForKey(
            "avatar_v2_$safeKey",
            avatarUrl.substringAfterLast('/').substringBefore('?')
        )
        if (!file.isFile || file.length() == 0L) return null
        val decoded = SyndicCrypt.decodeBitmapFromEncryptedFile(file) ?: return null
        val scale = minOf(1f, 128f / maxOf(decoded.width, decoded.height))
        val result = if (scale < 1f) Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        ) else decoded
        cachedNotificationAvatars.put(avatarUrl, result)
        result
    }.getOrNull()
}

private fun postInvitationNotification(
    context: Context,
    title: String,
    messageBody: String,
    senderName: String,
    contactId: String,
    avatar: Bitmap? = null
) {
    val notificationId = "syndic_contact_invitation_$contactId".hashCode()
    val intent = Intent(context, MainActivity::class.java).apply {
        action = "com.jetamp.syndicate_app.action.OPEN_CONTACT_INVITATIONS"
        data = Uri.parse("syndic://contacts/invitations/$contactId")
        putExtra("notification_destination", "contacts")
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        notificationId,
        intent,
        com.jetamp.syndicate_app.util.Android12Utils.getPendingIntentFlags(
            mutable = false,
            extraFlags = PendingIntent.FLAG_UPDATE_CURRENT
        )
    )
    val tone = SyndicNotificationTone.selected(context)
    val channelId = SyndicNotificationTone.channelId(tone)
    SyndicNotificationTone.ensureChannel(context, tone)
    val builder = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(android.R.drawable.ic_menu_add)
        .setContentTitle(title)
        .setContentText(messageBody)
        .setCategory(NotificationCompat.CATEGORY_SOCIAL)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(pendingIntent)
    avatar?.let(builder::setLargeIcon)
    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        .notify(notificationId, builder.build())
    Log.i("SyndicFCM", "Contact invitation notification posted avatar=${avatar != null}")
}

internal fun postMessageNotification(
    context: Context,
    title: String,
    messageBody: String,
    senderName: String,
    roomType: String,
    roomId: String,
    avatar: Bitmap? = null,
    messageId: String? = null
) = synchronized(notificationHistoryLock) {
    postMessageNotificationLocked(context, title, messageBody, senderName, roomType, roomId, avatar, messageId)
}

private fun postMessageNotificationLocked(
    context: Context,
    title: String,
    messageBody: String,
    senderName: String,
    roomType: String,
    roomId: String,
    avatar: Bitmap? = null,
    messageId: String? = null
) {
        val shortcutId = "syndic_${roomType}_${roomId}"
        val peerBuilder = Person.Builder().setName(senderName)
        avatar?.let { peerBuilder.setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(it)) }
        val peer = peerBuilder.build()
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            data = Uri.parse("syndic://chat/$roomType/$roomId")
            putExtra("room_type", roomType)
            putExtra("room_id", roomId)
            putExtra("notification_room_title", title)
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            com.jetamp.syndicate_app.util.Android12Utils.getPendingIntentFlags(mutable = false, extraFlags = PendingIntent.FLAG_UPDATE_CURRENT)
        )

        val conversationShortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(senderName.take(40).ifBlank { "Chat Syndic" })
            .setLongLived(true)
            .setPerson(peer)
            .setIntent(intent)
            .build()
        val notificationPreferences = context.getSharedPreferences("syndic_notification_history", Context.MODE_PRIVATE)
        val shortcutStoredKey = "shortcut_stored:$shortcutId"
        if (!notificationPreferences.getBoolean(shortcutStoredKey, false)) {
            runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, conversationShortcut) }
                .onFailure { Log.w("SyndicFCM", "Conversation shortcut publish failed", it) }
            notificationPreferences.edit().putBoolean(shortcutStoredKey, true).apply()
        }

        val history = appendNotificationHistory(
            context = context,
            key = "conversation:$shortcutId",
            messageId = messageId,
            sender = senderName,
            body = messageBody
        )
        val messagingStyle = NotificationCompat.MessagingStyle(Person.Builder().setName("Syndic").build())
            .setConversationTitle(if (roomType == "circle") title else null)
        history.dropLast(1).forEach { item ->
            messagingStyle.addHistoricMessage(
                NotificationCompat.MessagingStyle.Message(
                    item.body,
                    item.timestamp,
                    Person.Builder().setName(item.sender).build()
                )
            )
        }
        val newest = history.lastOrNull()
        if (newest != null) {
            messagingStyle.addMessage(newest.body, newest.timestamp, peer)
        }

        val tone = SyndicNotificationTone.selected(context)
        val channelId = SyndicNotificationTone.channelId(tone)
        SyndicNotificationTone.ensureChannel(context, tone)
        val replyIntent = Intent(context, SyndicNotificationReplyReceiver::class.java).apply {
            action = "com.jetamp.syndicate_app.action.QUICK_REPLY.$shortcutId"
            putExtra(SyndicNotificationReplyReceiver.EXTRA_TITLE, title)
            putExtra(SyndicNotificationReplyReceiver.EXTRA_SENDER_NAME, senderName)
            putExtra(SyndicNotificationReplyReceiver.EXTRA_ROOM_TYPE, roomType)
            putExtra(SyndicNotificationReplyReceiver.EXTRA_ROOM_ID, roomId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            shortcutId.hashCode(),
            replyIntent,
            com.jetamp.syndicate_app.util.Android12Utils.getPendingIntentFlags(
                mutable = true,
                extraFlags = PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Balas",
            replyPendingIntent
        ).addRemoteInput(
            androidx.core.app.RemoteInput.Builder(SyndicNotificationReplyReceiver.KEY_TEXT_REPLY)
                .setLabel("Tulis balasan…")
                .build()
        ).setAllowGeneratedReplies(true).build()

        val notificationBuilder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(messageBody)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setStyle(messagingStyle)
            .setShortcutId(shortcutId)
            .setLocusId(androidx.core.content.LocusIdCompat(shortcutId))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(replyAction)
            .setContentIntent(pendingIntent)
        avatar?.let(notificationBuilder::setLargeIcon)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w("SyndicFCM", "Notification posting blocked by Android app-level setting")
        }

        notificationManager.notify(shortcutId.hashCode(), notificationBuilder.build())
        Log.i("SyndicFCM", "Notification posted channel=$channelId quickReply=true avatar=${avatar != null}")
}
