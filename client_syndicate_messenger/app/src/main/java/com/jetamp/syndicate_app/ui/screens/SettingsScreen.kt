package com.jetamp.syndicate_app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
