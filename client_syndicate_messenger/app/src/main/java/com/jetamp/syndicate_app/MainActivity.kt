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
        openContactInvitations = intent?.getStringExtra("notification_destination") == "contacts"

        val api = SyndicApiClient(applicationContext)

        setContent {
            SyndicTheme {
                MainRoot(
                    api = api,
                    incomingShare = incomingShare,
                    onShareConsumed = { incomingShare = emptyList() },
                    openContactsRequest = openContactInvitations,
                    onOpenContactsConsumed = { openContactInvitations = false }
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
        openContactInvitations = intent.getStringExtra("notification_destination") == "contacts"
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
