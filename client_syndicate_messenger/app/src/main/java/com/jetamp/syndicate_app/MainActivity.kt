package com.jetamp.syndicate_app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicDeviceIntegrity
import com.jetamp.syndicate_app.ui.screens.MainRoot
import com.jetamp.syndicate_app.ui.theme.SyndicTheme

class MainActivity : ComponentActivity() {

    // URI gambar yang dikirim dari galeri/aplikasi lain (menu "Bagikan / Kirim ke").
    // Diangkat sebagai state Compose agar MainRoot bisa langsung mengolahnya.
    private var incomingShare by mutableStateOf<List<Uri>>(emptyList())
    private var openContactInvitations by mutableStateOf(false)
    private var notificationRoom by mutableStateOf<Triple<String, String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Penanganan Android 12 Splash Screen API (Kompatibel dengan Android 11+)
        installSplashScreen()

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (SyndicDeviceIntegrity.isDeviceCompromisedOrEmulator()) {
            setContentView(
                TextView(this).apply {
                    text = "\n\n  [SECURITY VIOLATION]\n  Aplikasi ini tidak diizinkan berjalan di perangkat emulator, root, atau lingkungan Android palsu."
                    setTextColor(Color.RED)
                    textSize = 15f
                    setBackgroundColor(Color.BLACK)
                    gravity = Gravity.CENTER
                }
            )
            return
        }

        readShareIntent(intent)
        readNotificationRoom(intent)
        openContactInvitations = intent?.getStringExtra("notification_destination") == "contacts"

        val api = SyndicApiClient(applicationContext)

        setContent {
            SyndicTheme {
                MainRoot(
                    api = api,
                    incomingShare = incomingShare,
                    onShareConsumed = { incomingShare = emptyList() },
                    openContactsRequest = openContactInvitations,
                    onOpenContactsConsumed = { openContactInvitations = false },
                    notificationRoom = notificationRoom,
                    onNotificationRoomConsumed = { notificationRoom = null }
                )
            }
        }
    }

    // launchMode="singleTask": saat aplikasi sudah berjalan, share dari galeri
    // masuk lewat onNewIntent, bukan membuat instance baru.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readShareIntent(intent)
        readNotificationRoom(intent)
        openContactInvitations = intent.getStringExtra("notification_destination") == "contacts"
    }

    private fun readNotificationRoom(intent: Intent?) {
        if (intent == null) {
            notificationRoom = null
            return
        }
        val type = intent.getStringExtra("room_type")
            ?: intent.data?.pathSegments?.getOrNull(0)
        val id = intent.getStringExtra("room_id")
            ?: intent.data?.pathSegments?.getOrNull(1)
        notificationRoom = if (!id.isNullOrBlank() && type != null && type in setOf("direct", "circle")) {
            Triple(type, id, intent.getStringExtra("notification_room_title").orEmpty())
        } else null
    }

    private fun readShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> {
                listOfNotNull(
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                )
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: emptyList()
            }
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            incomingShare = uris
        }
    }
}
