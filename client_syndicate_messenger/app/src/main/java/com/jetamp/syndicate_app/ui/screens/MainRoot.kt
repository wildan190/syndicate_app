@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.jetamp.syndicate_app.ui.screens

import android.annotation.SuppressLint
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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jetamp.syndicate_app.R
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.cacheProfile
import com.jetamp.syndicate_app.data.syncFcmToken
import com.jetamp.syndicate_app.data.cachedProfile
import com.jetamp.syndicate_app.data.clearSession
import com.jetamp.syndicate_app.data.getProfile
import com.jetamp.syndicate_app.data.listCircles
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.listFeed
import com.jetamp.syndicate_app.data.listMessages
import com.jetamp.syndicate_app.data.roomType
import com.jetamp.syndicate_app.data.syncPendingOperations
import com.jetamp.syndicate_app.data.SyndicPresenceSocket
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.awaitCancellation
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainRoot(
    api: SyndicApiClient,
    incomingShare: List<Uri> = emptyList(),
    onShareConsumed: () -> Unit = {},
    openContactsRequest: Boolean = false,
    onOpenContactsConsumed: () -> Unit = {},
    notificationRoom: Triple<String, String, String>? = null,
    onNotificationRoomConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    var currentUser by remember { mutableStateOf<UserProfile?>(null) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedCircle by remember { mutableStateOf<CircleItem?>(null) }
    var chatListRefreshKey by remember { mutableIntStateOf(0) }
    var pendingChatDraft by remember { mutableStateOf<String?>(null) }
    // Menyimpan circle terakhir yang dibuka agar ruang chat tetap bisa digambar selama
    // animasi keluar (predictive back) sebelum state benar-benar ditutup.
    var displayedCircle by remember { mutableStateOf<CircleItem?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(openContactsRequest) {
        if (openContactsRequest) {
            selectedCircle = null
            selectedTab = 1
            onOpenContactsConsumed()
        }
    }

    LaunchedEffect(notificationRoom, currentUser?.id) {
        val request = notificationRoom ?: return@LaunchedEffect
        val user = currentUser ?: return@LaunchedEffect
        val (requestedType, requestedId, notificationTitle) = request
        val cachedRoom = withContext(Dispatchers.IO) {
            api.localStore.getRooms(user.id).firstOrNull {
                it.id == requestedId && it.roomType() == requestedType
            }
        }
        // Open immediately from SQLite. If the room row was evicted, a minimal
        // room identity still lets ChatRoomScreen load local messages and sync
        // the authoritative room in the background.
        val room = cachedRoom ?: CircleItem(
            id = requestedId,
            name = notificationTitle.ifBlank { if (requestedType == "direct") "Chat Pribadi" else "Grup" },
            kind = if (requestedType == "direct") "direct" else "group",
            ownerId = "",
            maxMembers = if (requestedType == "direct") 2 else 30,
            memberCount = if (requestedType == "direct") 2 else 0
        )
        selectedTab = 0
        selectedCircle = room
        onNotificationRoomConsumed()
    }

    // Circle yang sedang dipratinjau (tap-hold di daftar chat). Saat tidak null,
    // SELURUH layar diblur satu kali dan kartu pratinjau dirender tajam di atasnya.
    var previewedCircle by remember { mutableStateOf<CircleItem?>(null) }
    // Menahan circle terakhir agar kartu pratinjau tetap berisi selama animasi keluar.
    var previewShown by remember { mutableStateOf<CircleItem?>(null) }
    LaunchedEffect(previewedCircle) {
        if (previewedCircle != null) previewShown = previewedCircle
    }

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
            chatListRefreshKey++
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
        // A process can be killed while an optimistic send is in flight. Restore
        // those rows as retryable failures before the online sync loop starts.
        withContext(Dispatchers.IO) { api.localStore.recoverInterruptedOutgoing() }
        if (api.token != null) {
            // Tampilkan profil tersimpan lebih dulu supaya saat perangkat offline
            // (getProfile gagal) user TIDAK ter-logout keluar ke AuthScreen.
            api.cachedProfile()?.let { currentUser = it }
        }
        // Splash TIDAK menunggu jaringan: begitu profil cache (atau ketiadaan
        // token) selesai dibaca, layar utama langsung dirender. getProfile tetap
        // berjalan di belakang dan menyegarkan data begitu server terjangkau.
        // Sebelumnya splash menunggu timeout OkHttp (~15 dtk) saat offline, yang
        // terlihat seperti "stuck" setelah rotasi ke landscape.
        isLoading = false
        if (api.token != null) {
            api.syncFcmToken()
            api.getProfile().onSuccess {
                currentUser = it
                api.cacheProfile(it)
            }
        }
    }

    // Simpan profil terbaru ke disk kapan pun berubah (login / update profil),
    // agar saat offline aplikasi masih tahu siapa user yang sedang login.
    LaunchedEffect(currentUser) {
        currentUser?.let { api.cacheProfile(it) }
    }

    // A network transition refreshes every cached snapshot immediately, then
    // drains durable local mutations. Retry only while an outbox item remains.
    LaunchedEffect(isOnline, currentUser?.id) {
        val userId = currentUser?.id
        if (!isOnline || userId == null) return@LaunchedEffect
        api.listCircles()
        api.listContacts()
        api.listFeed()
        api.getProfile().onSuccess { refreshed ->
            currentUser = refreshed
            api.cacheProfile(refreshed)
        }
        api.syncPendingOperations()
        var retryDelayMs = 1_000L
        fun hasPendingWork(): Boolean = api.localStore.pendingOperations().isNotEmpty() ||
            api.localStore.failedOutgoingMessages(userId).any { it.deliveredAt == "failed" }
        while (isOnline && currentUser?.id == userId && hasPendingWork()) {
            val result = api.syncPendingOperations()
            if (result.isSuccess) retryDelayMs = 1_000L
            else {
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
            }
        }
    }

    LaunchedEffect(isOnline, currentUser?.id) {
        val userId = currentUser?.id ?: return@LaunchedEffect
        api.localStore.changes.collect {
            var retryDelayMs = 1_000L
            fun hasPendingWork(): Boolean = api.localStore.pendingOperations().isNotEmpty() ||
                api.localStore.failedOutgoingMessages(userId).isNotEmpty()
            while (isOnline && currentUser?.id == userId && hasPendingWork()) {
                val result = api.syncPendingOperations()
                if (result.isSuccess) {
                    retryDelayMs = 1_000L
                    api.cachedProfile()?.let { currentUser = it }
                } else {
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    // Socket kehadiran app-level: selama user login, satu websocket tetap hidup
    // sehingga server menandai user ONLINE dan user lain melihat statusnya
    // berubah realtime tanpa harus membuka ruang chat tertentu.
    val presenceSocket = remember { SyndicPresenceSocket(api) }
    DisposableEffect(Unit) {
        onDispose { presenceSocket.stop() }
    }
    LaunchedEffect(currentUser?.id) {
        currentUser?.let { presenceSocket.start(it.id) } ?: presenceSocket.stop()
    }

    // Catch up SQLite previews and rejoin room topics whenever the process returns
    // to the foreground. A live WebSocket can be suspended by Android in background.
    LaunchedEffect(currentUser?.id, isOnline) {
        val userId = currentUser?.id ?: return@LaunchedEffect
        if (!isOnline) return@LaunchedEffect
        ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            api.syncFcmToken()
            presenceSocket.reconnect()
            val rooms = api.listCircles().getOrNull() ?: api.localStore.getRooms(userId)
            rooms.forEach { room -> api.listMessages(room.roomType(), room.id) }
            awaitCancellation()
        }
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
        // Dua-panel (master-detail) hanya untuk layar LEBAR: tablet/foldable
        // dalam orientasi LANDSCAPE (lebar > tinggi, >= 720dp). Tablet dalam
        // PORTRAIT tetap satu container penuh — layout sempit-tinggi tidak cocok
        // untuk daftar + panel chat berdampingan.
        val isExpanded = maxWidth >= 720.dp && maxWidth > maxHeight

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = if (isExpanded) 1280.dp else 720.dp)
                .fillMaxHeight()
                .background(Color.Transparent)
        ) {
            // SATU lapisan blur untuk seluruh layar (topbar + konten tab + bottom
            // bar) saat pratinjau tap-hold aktif. Diblur sekali di level akar agar
            // tidak ada garis batas antar-elemen yang diblur secara terpisah.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(
                        radius = if (previewedCircle != null) 24.dp else 0.dp,
                        edgeTreatment = BlurredEdgeTreatment.Unbounded
                    )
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
                            chatListRefreshKey++
                            pendingChatDraft = null
                        }
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.width(380.dp).fillMaxHeight()) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    SyndicTopBar(
                                        modifier = Modifier,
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
                                                    onPreviewChange = { previewedCircle = it },
                                                    refreshKey = chatListRefreshKey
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
                                }
                                SyndicBottomBar(
                                    selectedTab = selectedTab,
                                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                                ) { selectedTab = it }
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
                                        modifier = Modifier.fillMaxSize().background(Color.Transparent),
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
                                .background(Color.Transparent)
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // Top bar & bottom bar selalu ter-render (tidak dilepas saat ruang
                                // chat dibuka) agar area pager tidak berubah ukuran -> tanpa reflow.
                                SyndicTopBar(
                                    modifier = Modifier,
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
                                    // Tap bottom navigation berpindah langsung; animasi geser
                                    // hanya dijalankan oleh gesture pengguna di HorizontalPager.
                                    LaunchedEffect(selectedTab) {
                                        if (pagerState.settledPage != selectedTab) {
                                            pagerState.scrollToPage(selectedTab)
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
                                                onPreviewChange = { previewedCircle = it },
                                                refreshKey = chatListRefreshKey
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

                            }
                            SyndicBottomBar(
                                selectedTab = selectedTab,
                                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                            ) { selectedTab = it }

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
                                            chatListRefreshKey++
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
            }

            // Overlay pratinjau chat — dirender di atas lapisan blur sehingga kartu
            // pratinjau tetap tajam sementara seluruh layar di belakangnya ter-blur
            // satu kali (tanpa garis batas antar-elemen).
            AnimatedVisibility(
                visible = previewedCircle != null,
                enter = fadeIn(animationSpec = tween(180)) +
                    scaleIn(
                        initialScale = 0.88f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    ),
                exit = fadeOut(animationSpec = tween(180)) +
                    scaleOut(targetScale = 0.92f, animationSpec = tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                val shownCircle = previewShown
                val previewUser = currentUser
                if (shownCircle != null && previewUser != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SyndicColors.PureBlack.copy(alpha = 0.18f))
                            .clickable { previewedCircle = null },
                        contentAlignment = Alignment.Center
                    ) {
                        ChatPreviewCard(
                            api = api,
                            currentUser = previewUser,
                            circle = shownCircle
                        )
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
        ShareTargetSheet(
            api = api,
            currentUser = currentUser,
            photoCount = sharePendingFiles.size,
            circles = shareCircles,
            loading = shareCirclesLoading,
            onPick = { circle ->
                selectedCircle = circle
                showSharePicker = false
            },
            onDismiss = {
                showSharePicker = false
                sharePendingFiles = emptyList()
            }
        )
    }
}
