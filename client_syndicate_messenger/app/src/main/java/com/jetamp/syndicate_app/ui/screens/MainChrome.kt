package com.jetamp.syndicate_app.ui.screens

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jetamp.syndicate_app.R
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Top bar gelap premium: judul SYNDIC, indikator koneksi, ikon, dan kolom pencarian. */
@Composable
internal fun SyndicTopBar(
    modifier: Modifier = Modifier,
    isOnline: Boolean = true,
    searchQuery: String? = null,
    onSearchChange: (String) -> Unit = {},
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SyndicColors.PureBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SYNDIC",
                color = SyndicColors.PureWhite,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp,
                letterSpacing = 4.sp,
                modifier = Modifier.weight(1f)
            )
            // Indikator konek ulang: hijau = terhubung, merah = terputus.
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (isOnline) Color(0xFF22C55E) else Color(0xFFEF4444))
            )
            Spacer(modifier = Modifier.width(16.dp))
            Icon(
                imageVector = Icons.Outlined.NotificationsNone,
                contentDescription = "Notifikasi",
                tint = SyndicColors.PureWhite,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(18.dp))
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "Pengaturan",
                tint = SyndicColors.PureWhite,
                modifier = Modifier
                    .size(22.dp)
                    .clickable(onClick = onOpenSettings)
            )
        }

        // Kolom pencarian dibungkus di dalam topbar (khusus halaman Chats),
        // sehingga tidak lagi memakan ruang sebagai elemen terpisah di daftar.
        if (searchQuery != null) {
            TopBarSearchField(
                query = searchQuery,
                onQueryChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            )
        }
    }
    com.jetamp.syndicate_app.ui.theme.SyndicDivider(color = Color(0xFF27272A))
}

/** Kolom pencarian bergaya gelap yang menyatu dengan topbar. */
@Composable
internal fun TopBarSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(SyndicShapes.Pill)
            .background(Color(0xFF18181B))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = Color(0xFF71717A),
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = "Cari chat, kontak, atau PIN...",
                    color = Color(0xFF71717A),
                    fontSize = 13.sp
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = SyndicColors.PureWhite, fontSize = 13.sp),
                cursorBrush = SolidColor(SyndicColors.PureWhite),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Bersihkan pencarian",
                tint = Color(0xFFA1A1AA),
                modifier = Modifier
                    .size(16.dp)
                    .clickable { onQueryChange("") }
            )
        }
    }
}

/** Bottom navigation putih dengan indikator pill lembut untuk item aktif. */
@Composable
internal fun SyndicBottomBar(selectedTab: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val tabs = listOf("Chats", "Kontak", "Momen", "Profil")
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SyndicColors.PureWhite)
    ) {
        com.jetamp.syndicate_app.ui.theme.SyndicDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            tabs.forEachIndexed { index, label ->
                val active = selectedTab == index
                val contentColor = if (active) SyndicColors.PureBlack else SyndicColors.InkSubtle
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SyndicShapes.Small)
                        .clickable { onSelect(index) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .clip(SyndicShapes.Pill)
                            .background(if (active) SyndicColors.SurfaceElevated else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = when (index) {
                                0 -> if (active) Icons.AutoMirrored.Filled.Chat else Icons.AutoMirrored.Outlined.Chat
                                1 -> if (active) Icons.Filled.People else Icons.Outlined.People
                                2 -> if (active) Icons.Filled.DynamicFeed else Icons.Outlined.DynamicFeed
                                else -> if (active) Icons.Filled.Person else Icons.Outlined.Person
                            },
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = label,
                        color = contentColor,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 10.sp,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }
    }
}
