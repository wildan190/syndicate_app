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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainRoot(
    api: SyndicApiClient,
    incomingShare: List<Uri> = emptyList(),
    onShareConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    var currentUser by remember { mutableStateOf<UserProfile?>(null) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedCircle by remember { mutableStateOf<CircleItem?>(null) }
    var pendingChatDraft by remember { mutableStateOf<String?>(null) }
    // Menyimpan circle terakhir yang dibuka agar ruang chat tetap bisa digambar selama
    // animasi keluar (predictive back) sebelum state benar-benar ditutup.
    var displayedCircle by remember { mutableStateOf<CircleItem?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    // True saat pratinjau chat (long-press di daftar chat) aktif -> topbar & bottom
    // navbar ikut diblur agar efek frosted glass menyeluruh.
    var chatsPreviewActive by remember { mutableStateOf(false) }

    // Halaman Pengaturan (berisi Device ID perangkat) tampil sebagai overlay penuh.
    var showSettings by remember { mutableStateOf(false) }

    // Query pencarian daftar chat. Diangkat ke sini agar kolom pencarian bisa
    // diletakkan di dalam topbar (dibungkus), bukan sebagai elemen terpisah di konten.
    var chatsSearch by rememberSaveable { mutableStateOf("") }

    // ---- Alur "Bagikan dari galeri" ----
    // Gambar yang masuk dari intent share (ACTION_SEND) disalin ke cache lebih dulu,
    // lalu user memilih tujuan (circle) lewat bottom sheet sebelum dikirim.
    var sharePendingFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSharePicker by remember { mutableStateOf(false) }
    var shareCircles by remember { mutableStateOf<List<CircleItem>>(emptyList()) }
    var shareCirclesLoading by remember { mutableStateOf(false) }

    // Status konektivitas perangkat (dot merah/hijau di topbar). Bukan status login,
    // jadi kehilangan jaringan tidak pernah mengeluarkan user dari sesi.
    val isOnline = rememberIsOnline()

    // Cached Feed state
    var cachedFeedList by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var cachedFeedContacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var feedIsLoaded by remember { mutableStateOf(false) }

    var hasRequestedNotif by remember { mutableStateOf(false) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    // 0f = ruang chat menutupi penuh; 1f = ruang chat tergeser keluar layar.
    // Satu sumber kebenaran untuk animasi buka/tutup + predictive back.
    val roomSlide = remember { Animatable(1f) }
    // Dikontrol oleh dua nilai (bukan progress tiap frame) agar pembacaan roomSlide.value
    // terjadi sebagai deferred read di graphicsLayer -> tidak memicu recomposisi besar.
    var roomVisible by remember { mutableStateOf(false) }

    LaunchedEffect(selectedCircle) {
        if (selectedCircle != null) {
            displayedCircle = selectedCircle
            roomVisible = true
            roomSlide.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
        } else {
            roomSlide.animateTo(1f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
            roomVisible = false
        }
    }

    // Predictive back (Android 13+): ruang chat mengikuti gesture back sistem sehingga
    // terlihat pratinjau "kembali ke daftar chat" sebelum navigasi dikomit.
    PredictiveBackHandler(enabled = selectedCircle != null) { progress ->
        try {
            progress.collect { event -> roomSlide.snapTo(event.progress) }
            selectedCircle = null
            pendingChatDraft = null
        } catch (cancellation: CancellationException) {
            // Gesture dibatalkan -> kembalikan ruang chat ke posisi terbuka.
            roomSlide.animateTo(0f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
            throw cancellation
        }
    }

    BackHandler(enabled = selectedCircle == null && selectedTab != 0) {
        selectedTab = 0
    }

    // Tombol back sistem menutup halaman Pengaturan lebih dulu.
    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    LaunchedEffect(currentUser) {
        if (currentUser != null && !hasRequestedNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasRequestedNotif = true
            val perm = android.Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(context, perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(perm)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (api.token != null) {
            // Tampilkan profil tersimpan lebih dulu supaya saat perangkat offline
            // (getProfile gagal) user TIDAK ter-logout keluar ke AuthScreen.
            api.cachedProfile()?.let { currentUser = it }
            api.getProfile().onSuccess {
                currentUser = it
                api.cacheProfile(it)
            }
        }
        isLoading = false
    }

    // Simpan profil terbaru ke disk kapan pun berubah (login / update profil),
    // agar saat offline aplikasi masih tahu siapa user yang sedang login.
    LaunchedEffect(currentUser) {
        currentUser?.let { api.cacheProfile(it) }
    }

    // Tangani gambar yang dibagikan dari galeri: salin ke cache lokal dulu (agar
    // izin URI sementara tidak kedaluwarsa), lalu tampilkan pemilih tujuan.
    LaunchedEffect(incomingShare) {
        if (incomingShare.isNotEmpty()) {
            val files = withContext(Dispatchers.IO) {
                incomingShare.mapIndexedNotNull { idx, uri ->
                    runCatching {
                        api.localStore
                            .cacheFileFromUri(uri, "share_${System.currentTimeMillis()}_$idx.jpg")
                            .first.absolutePath
                    }.getOrNull()
                }
            }
            onShareConsumed()
            if (files.isNotEmpty()) {
                sharePendingFiles = files
                showSharePicker = true
            }
        }
    }

    // Muat daftar circle sekali saat pemilih tujuan dibuka.
    LaunchedEffect(showSharePicker) {
        if (showSharePicker && shareCircles.isEmpty() && !shareCirclesLoading) {
            shareCirclesLoading = true
            api.listCircles().onSuccess { shareCircles = it }
            shareCirclesLoading = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.Canvas)
    ) {
        val isExpanded = maxWidth >= 720.dp
        // Blur diterapkan ke topbar & bottom navbar saat pratinjau chat aktif,
        // sehingga efek frosted-glass mencakup seluruh layar (bukan hanya konten).
        val chromeBlur = if (chatsPreviewActive) {
            Modifier.blur(18.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = if (isExpanded) 1280.dp else 720.dp)
                .fillMaxHeight()
                .background(SyndicColors.PureWhite)
        ) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SyndicColors.PureBlack),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(id = R.drawable.syndic_logo),
                                contentDescription = "SYNDIC",
                                modifier = Modifier.size(132.dp)
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Text(
                                text = "SYNDIC",
                                color = SyndicColors.PureWhite,
                                fontWeight = FontWeight.Black,
                                fontSize = 22.sp,
                                letterSpacing = 6.sp
                            )
                        }
                    }
                }

                currentUser == null -> {
                    AuthScreen(
                        api = api,
                        onAuthenticated = { authedUser -> currentUser = authedUser }
                    )
                }

                else -> {
                    val user = currentUser!!
                    if (isExpanded) {
                        // Foldable / Tablet Two-Pane Master-Detail Layout
                        // Back menutup panel chat di kanan lebih dulu (dua-panel tidak
                        // memakai predictive back karena panel tidak digeser penuh).
                        BackHandler(enabled = selectedCircle != null) {
                            selectedCircle = null
                            pendingChatDraft = null
                        }
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.width(380.dp).fillMaxHeight()) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    SyndicTopBar(
                                        modifier = chromeBlur,
                                        isOnline = isOnline,
                                        searchQuery = if (selectedTab == 0) chatsSearch else null,
                                        onSearchChange = { chatsSearch = it },
                                        onOpenSettings = { showSettings = true }
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        Crossfade(
                                            targetState = selectedTab,
                                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                            label = "tab_crossfade"
                                        ) { tab ->
                                            when (tab) {
                                                0 -> ChatsTab(
                                                    api = api,
                                                    currentUser = user,
                                                    searchQuery = chatsSearch,
                                                    onSearchChange = { chatsSearch = it },
                                                    onOpenCircle = { selectedCircle = it },
                                                    onPreviewChange = { chatsPreviewActive = it }
                                                )
                                                1 -> ContactsTab(
                                                    api = api,
                                                    currentUser = user,
                                                    onOpenDirectChat = { circle ->
                                                        selectedCircle = circle
                                                        selectedTab = 0
                                                    }
                                                )
                                                2 -> FeedTab(
                                                    api = api,
                                                    currentUser = user,
                                                    feed = cachedFeedList,
                                                    acceptedContacts = cachedFeedContacts,
                                                    isLoaded = feedIsLoaded,
                                                    onFeedUpdated = { newFeed, newContacts ->
                                                        cachedFeedList = newFeed
                                                        cachedFeedContacts = newContacts
                                                        feedIsLoaded = true
                                                    },
                                                    onOpenDirectChat = { circle, draft ->
                                                        pendingChatDraft = draft
                                                        selectedCircle = circle
                                                        selectedTab = 0
                                                    }
                                                )
                                                3 -> ProfileTab(
                                                    api = api,
                                                    currentUser = user,
                                                    onProfileUpdated = { currentUser = it },
                                                    onLogout = {
                                                        api.clearSession()
                                                        currentUser = null
                                                        selectedCircle = null
                                                        selectedTab = 0
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    SyndicBottomBar(selectedTab = selectedTab, modifier = chromeBlur) { selectedTab = it }
                                }
                            }
                            com.jetamp.syndicate_app.ui.theme.SyndicDivider(modifier = Modifier.fillMaxHeight().width(1.dp))
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                if (selectedCircle != null) {
                                    ChatRoomScreen(
                                        api = api,
                                        currentUser = user,
                                        circle = selectedCircle!!,
                                        initialDraft = pendingChatDraft,
                                        initialShareFiles = sharePendingFiles,
                                        onShareConsumed = { sharePendingFiles = emptyList() },
                                        onBack = {
                                            selectedCircle = null
                                            pendingChatDraft = null
                                            sharePendingFiles = emptyList()
                                        }
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(SyndicColors.PureWhite),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "PILIH RUANG CHAT UNTUK MEMULAI",
                                            color = SyndicColors.InkSubtle,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            letterSpacing = 1.2.sp
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Compact / Folded Phone Single-Pane Layout
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SyndicColors.PureWhite)
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // Top bar & bottom bar selalu ter-render (tidak dilepas saat ruang
                                // chat dibuka) agar area pager tidak berubah ukuran -> tanpa reflow.
                                SyndicTopBar(
                                    modifier = chromeBlur,
                                    isOnline = isOnline,
                                    searchQuery = if (selectedTab == 0) chatsSearch else null,
                                    onSearchChange = { chatsSearch = it },
                                    onOpenSettings = { showSettings = true }
                                )

                                Box(modifier = Modifier.weight(1f)) {
                                    val pagerState = rememberPagerState(pageCount = { 4 })

                                    // Pager -> tab terpilih. Memakai settledPage (bukan currentPage)
                                    // agar penulisan state tidak terjadi di tengah animasi programatik,
                                    // yang tadinya membatalkan animasi sehingga hanya bergeser sepotong.
                                    LaunchedEffect(pagerState) {
                                        snapshotFlow { pagerState.settledPage }.collect { page ->
                                            if (selectedTab != page) selectedTab = page
                                        }
                                    }
                                    // Tab terpilih -> pager: navigasi programatik menggeser halaman
                                    // ke tab tujuan dengan animasi penuh.
                                    LaunchedEffect(selectedTab) {
                                        if (pagerState.settledPage != selectedTab) {
                                            pagerState.animateScrollToPage(selectedTab)
                                        }
                                    }

                                    HorizontalPager(
                                        state = pagerState,
                                        // Geser antar tab hanya aktif saat ruang chat tertutup agar
                                        // tidak bentrok dengan gesture swipe-back di dalam chat.
                                        userScrollEnabled = selectedCircle == null,
                                        modifier = Modifier.fillMaxSize()
                                    ) { page ->
                                        when (page) {
                                            0 -> ChatsTab(
                                                api = api,
                                                currentUser = user,
                                                searchQuery = chatsSearch,
                                                onSearchChange = { chatsSearch = it },
                                                onOpenCircle = { selectedCircle = it },
                                                onPreviewChange = { chatsPreviewActive = it }
                                            )
                                            1 -> ContactsTab(
                                                api = api,
                                                currentUser = user,
                                                // Jangan pindah tab di sini: overlay ruang chat ada di
                                                // level akar sehingga tidak perlu animasi pager (yang
                                                // tadinya bertabrakan dengan slide ruang chat).
                                                onOpenDirectChat = { selectedCircle = it }
                                            )
                                            2 -> FeedTab(
                                                api = api,
                                                currentUser = user,
                                                feed = cachedFeedList,
                                                acceptedContacts = cachedFeedContacts,
                                                isLoaded = feedIsLoaded,
                                                onFeedUpdated = { newFeed, newContacts ->
                                                    cachedFeedList = newFeed
                                                    cachedFeedContacts = newContacts
                                                    feedIsLoaded = true
                                                },
                                                onOpenDirectChat = { circle, draft ->
                                                    pendingChatDraft = draft
                                                    selectedCircle = circle
                                                }
                                            )
                                            else -> ProfileTab(
                                                api = api,
                                                currentUser = user,
                                                onProfileUpdated = { currentUser = it },
                                                onLogout = {
                                                    api.clearSession()
                                                    currentUser = null
                                                    selectedCircle = null
                                                    selectedTab = 0
                                                }
                                            )
                                        }
                                    }
                                }

                                SyndicBottomBar(selectedTab = selectedTab, modifier = chromeBlur) { selectedTab = it }
                            }

                            // Ruang chat ditempatkan di level akar (bukan di dalam halaman
                            // HorizontalPager) sehingga membuka chat dari tab mana pun hanya
                            // memicu satu gerak: slide ruang chat itu sendiri.
                            if (roomVisible && displayedCircle != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { translationX = roomSlide.value * size.width }
                                ) {
                                    ChatRoomScreen(
                                        api = api,
                                        currentUser = user,
                                        circle = displayedCircle!!,
                                        initialDraft = if (selectedCircle != null) pendingChatDraft else null,
                                        initialShareFiles = if (selectedCircle != null) sharePendingFiles else emptyList(),
                                        onShareConsumed = { sharePendingFiles = emptyList() },
                                        onBack = {
                                            selectedCircle = null
                                            pendingChatDraft = null
                                            sharePendingFiles = emptyList()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Overlay halaman Pengaturan (Device ID) di atas seluruh konten tab.
            if (showSettings && currentUser != null) {
                Box(modifier = Modifier.matchParentSize()) {
                    SettingsScreen(api = api, onBack = { showSettings = false })
                }
            }
        }
    }

    // Bottom sheet pemilih tujuan saat membagikan foto dari galeri.
    if (showSharePicker) {
        ModalBottomSheet(
            onDismissRequest = {
                showSharePicker = false
                sharePendingFiles = emptyList()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SyndicColors.PureWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "BAGIKAN KE",
                    color = SyndicColors.PureBlack,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 1.5.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Kirim ${sharePendingFiles.size} foto ke ruang chat:",
                    color = SyndicColors.InkMuted,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (shareCirclesLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = SyndicColors.PureBlack,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                } else if (shareCircles.isEmpty()) {
                    Text(
                        text = "Belum ada ruang chat. Mulai percakapan dulu.",
                        color = SyndicColors.InkSubtle,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                    ) {
                        items(shareCircles, key = { it.id }) { circle ->
                            val displayName = if (circle.kind == "direct") {
                                circle.members.firstOrNull { it.id != currentUser?.id }?.displayName
                                    ?: circle.name
                            } else {
                                circle.name
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SyndicShapes.Field)
                                    .clickable {
                                        selectedCircle = circle
                                        showSharePicker = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    api = api,
                                    name = displayName,
                                    avatarUrl = null,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        color = SyndicColors.PureBlack,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (circle.kind == "direct") "Pesan pribadi" else "${circle.memberCount} anggota",
                                        color = SyndicColors.InkSubtle,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Top bar gelap premium: judul SYNDIC, indikator koneksi, ikon, dan kolom pencarian. */
@Composable
private fun SyndicTopBar(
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
private fun TopBarSearchField(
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

/**
 * Memantau konektivitas jaringan perangkat. Dipakai hanya untuk indikator
 * merah/hijau di topbar — bukan untuk logout, sehingga kehilangan koneksi
 * tidak mengakhiri sesi.
 */
@Composable
private fun rememberIsOnline(): Boolean {
    val context = LocalContext.current
    var online by remember {
        mutableStateOf(
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(true)
        )
    }

    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                online = true
            }

            override fun onLost(network: Network) {
                val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        onDispose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    return online
}

/** Bottom navigation putih dengan indikator pill lembut untuk item aktif. */
@Composable
private fun SyndicBottomBar(selectedTab: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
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
