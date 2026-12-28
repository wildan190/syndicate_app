package com.jetamp.syndicate_app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicNotificationTone
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicSectionHeader

private data class ChangelogEntry(
    val title: String,
    val details: List<String>,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val changelogEntries = listOf(
    ChangelogEntry(
        title = "Chat dan balasan",
        details = listOf(
            "Balasan menampilkan konteks pesan dan bisa membuka percakapan terkait.",
            "Lampiran foto jamak tampil bertumpuk dan dapat digeser.",
            "Bubble pesan pendek dibuat lebih ringkas."
        ),
        icon = Icons.Default.ChatBubbleOutline
    ),
    ChangelogEntry(
        title = "Kamera dan foto",
        details = listOf(
            "Preview kamera portrait dengan autofocus pada titik sentuh.",
            "Geser dari titik AF untuk mengatur exposure.",
            "Foto diproses lewat NDK dan disimpan sebagai HEIC pada perangkat yang mendukung."
        ),
        icon = Icons.Default.CameraAlt
    ),
    ChangelogEntry(
        title = "Lampiran",
        details = listOf(
            "Preview gambar, GIF, dan PDF tersedia di ruang chat.",
            "Foto hasil anotasi dikirim kembali sebagai lampiran gambar.",
            "Pilihan lampiran dibatasi ke format yang didukung aplikasi."
        ),
        icon = Icons.Default.PhotoLibrary
    ),
    ChangelogEntry(
        title = "Notifikasi",
        details = listOf(
            "Balas pesan langsung dari notifikasi.",
            "Percakapan menyimpan riwayat pesan di notifikasi."
        ),
        icon = Icons.Default.NotificationsActive
    ),
    ChangelogEntry(
        title = "Sinkronisasi lokal dan jaringan",
        details = listOf(
            "Daftar chat dan percakapan membaca data lokal lebih dulu.",
            "Pembaruan jaringan menyegarkan state chat tanpa perlu membuka ulang room.",
            "Room direct dari notifikasi memuat identitas dan pesan lokal/jaringan, dengan retry singkat saat koneksi terlambat.",
            "Balasan cepat disimpan ke SQLite dan tidak memaksa panel notifikasi melakukan layout ulang."
        ),
        icon = Icons.Default.CloudSync
    ),
    ChangelogEntry(
        title = "Kenyamanan percakapan",
        details = listOf(
            "Posisi awal chat menunggu pemuatan SQLite lalu langsung menuju pesan terakhir.",
            "Scroll tidak lagi dipaksa saat keyboard berubah; pesan baru hanya mengikuti jika kamu berada dekat bawah.",
            "Tautan punya indikator muat dan tombol untuk membukanya di browser."
        ),
        icon = Icons.Default.ChatBubbleOutline
    ),
    ChangelogEntry(
        title = "Kamera dan kirim foto",
        details = listOf(
            "Tombol rana memberi bunyi cekrek dan haptic feedback.",
            "Foto kamera menampilkan pratinjau dengan pilihan ambil ulang atau kirim."
        ),
        icon = Icons.Default.CameraAlt
    )
)

/**
 * Halaman Pengaturan. Salah satu menunya menampilkan Device ID perangkat
 * (dipakai backend untuk mengikat sesi) beserta model perangkat.
 */
@Composable
fun SettingsScreen(api: SyndicApiClient, onBack: () -> Unit) {
    val context = LocalContext.current
    var notificationTone by remember { mutableStateOf(SyndicNotificationTone.selected(context)) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.PureWhite)
    ) {
        // Top bar gelap dengan tombol kembali (konsisten dengan top bar utama).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SyndicColors.PureBlack)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onBack)
                    .padding(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali",
                    tint = SyndicColors.PureWhite,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "PENGATURAN",
                color = SyndicColors.PureWhite,
                fontWeight = FontWeight.Black,
                fontSize = 16.sp,
                letterSpacing = 3.sp
            )
        }
        SyndicDivider(color = Color(0xFF27272A))

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item { SyndicSectionHeader(title = "Perangkat") }
            item {
                SettingsInfoRow(label = "Device ID", value = api.deviceId, monospace = true)
                SyndicDivider()
                SettingsInfoRow(label = "Model Perangkat", value = api.hardwareModel, monospace = false)
                SyndicDivider()
            }
            item { SyndicSectionHeader(title = "Nada notifikasi") }
            item {
                NotificationToneRow(
                    title = "BBM",
                    subtitle = "Nada pesan Syndic",
                    selected = notificationTone == SyndicNotificationTone.BBM,
                    onClick = {
                        notificationTone = SyndicNotificationTone.BBM
                        SyndicNotificationTone.setSelected(context, notificationTone)
                    }
                )
                SyndicDivider()
                NotificationToneRow(
                    title = "Vertu · Semplice",
                    subtitle = "Pilihan nada kedua",
                    selected = notificationTone == SyndicNotificationTone.VERTU,
                    onClick = {
                        notificationTone = SyndicNotificationTone.VERTU
                        SyndicNotificationTone.setSelected(context, notificationTone)
                    }
                )
                SyndicDivider()
            }
            item { SyndicSectionHeader(title = "Changelog") }
            items(changelogEntries.size) { index ->
                ChangelogCard(entry = changelogEntries[index])
            }
            item { Spacer(modifier = Modifier.height(18.dp)) }
        }
    }
}

@Composable
private fun ChangelogCard(entry: ChangelogEntry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF1F5F9))
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color(0xFFDBEAFE)),
            contentAlignment = Alignment.Center
        ) {
            Icon(entry.icon, contentDescription = null, tint = Color(0xFF0879D1), modifier = Modifier.size(19.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.title, color = SyndicColors.PureBlack, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            entry.details.forEach { detail ->
                Row(modifier = Modifier.padding(top = 3.dp), verticalAlignment = Alignment.Top) {
                    Text("•", color = Color(0xFF0879D1), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(detail, color = SyndicColors.InkSubtle, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun NotificationToneRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SyndicColors.PureWhite)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = SyndicColors.PureBlack, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SyndicColors.InkSubtle, fontSize = 11.sp)
        }
        RadioButton(selected = selected, onClick = onClick)
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String, monospace: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SyndicColors.PureWhite)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = label.uppercase(),
            color = SyndicColors.InkSubtle,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            color = SyndicColors.PureBlack,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
