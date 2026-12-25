package com.jetamp.syndicate_app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.FiberNew
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.ui.components.SwipeableCircleRow
import com.jetamp.syndicate_app.ui.components.SyndicLuxuryChatBackground
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
import com.jetamp.syndicate_app.ui.viewmodel.ChatFilter
import com.jetamp.syndicate_app.ui.viewmodel.ChatsViewModel
import com.jetamp.syndicate_app.ui.viewmodel.ChatsViewModelFactory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsTab(
    api: SyndicApiClient,
    currentUser: UserProfile,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onOpenCircle: (CircleItem) -> Unit,
    onPreviewChange: (Boolean) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var previewCircle by remember { mutableStateOf<CircleItem?>(null) }
    // Menahan circle terakhir agar kartu pratinjau tetap punya isi selama animasi keluar.
    var previewShown by remember { mutableStateOf<CircleItem?>(null) }
    // Bottom sheet "Chat Baru": daftar kontak + kolom pencarian, slide-up & bisa diperbesar.
    var showNewChatSheet by remember { mutableStateOf(false) }
    var newChatSearch by remember { mutableStateOf("") }
    var startingChatFor by remember { mutableStateOf<String?>(null) }

    val viewModel: ChatsViewModel = viewModel(
        factory = ChatsViewModelFactory(api, currentUser.id)
    )
    val uiState by viewModel.uiState.collectAsState()

    // Kontak diterima untuk sheet "Chat Baru".
    val acceptedContacts = remember(uiState.contacts, currentUser.id) {
        uiState.contacts
            .filter { it.status == "accepted" }
            .map { if (it.requester.id == currentUser.id) it.recipient else it.requester }
            .filter { it.id != currentUser.id }
            .distinctBy { it.id }
    }

    // Laporkan ke induk (MainRoot) saat pratinjau aktif, agar topbar & bottom
    // navbar ikut diblur — bukan hanya konten tab ini.
    LaunchedEffect(previewCircle) {
        onPreviewChange(previewCircle != null)
        if (previewCircle != null) previewShown = previewCircle
    }

    LaunchedEffect(Unit) {
        viewModel.loadLocalAndRefresh()
        viewModel.refresh()
    }

    // Sinkronisasi berkala daftar circle dari server: circle basi (sisa akun lama
    // atau setelah DB server direset) ikut terpangkas sehingga kirim pesan tidak 403.
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            viewModel.refresh()
        }
    }

    val filteredCircles = uiState.circles.filter { circle ->
        if (circle.isArchived != uiState.showArchived) return@filter false

        val peer = uiState.peerMap[circle.id]
        val isDirect = circle.kind == "direct" || circle.memberCount <= 2
        val titleName = if (isDirect) {
            peer?.displayName ?: circle.members.firstOrNull { it.id != currentUser.id }?.displayName?.takeIf { it != currentUser.displayName } ?: "Chat Pribadi"
        } else {
            peer?.displayName ?: circle.name
        }
        val q = searchQuery.trim()
        val matchesSearch = q.isEmpty() ||
            titleName.contains(q, ignoreCase = true) ||
            circle.name.contains(q, ignoreCase = true) ||
            (peer?.pin?.contains(q, ignoreCase = true) == true)

        if (!matchesSearch) return@filter false

        val hasUnread = uiState.unreadMap[circle.id] == true

        when (uiState.filterTab) {
            ChatFilter.ALL -> true
            ChatFilter.DIRECT -> isDirect
            ChatFilter.GROUP -> !isDirect
            ChatFilter.UNREAD -> hasUnread
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.PureWhite)
    ) {
        // Konten utama; diblur saat pratinjau chat terbuka (frosted glass),
        // bukan digelapkan dengan scrim. Blur memakai edge treatment Unbounded
        // supaya tepinya melebur halus (tanpa "batas" kotak yang terlihat).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(
                    radius = if (previewCircle != null) 20.dp else 0.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                )
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.height(12.dp))

                // 1 Section, 2 Parts: Primary buttons ("Semua" & "Grup") + Dropdown/Select Option ("Pribadi" & "Baru")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val primaryTabs = listOf(
                        ChatFilter.ALL to "Semua",
                        ChatFilter.GROUP to "Grup"
                    )
                    primaryTabs.forEach { (tab, label) ->
                        val active = uiState.filterTab == tab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(SyndicShapes.Pill)
                                .background(if (active) SyndicColors.PureBlack else SyndicColors.SurfaceElevated)
                                .clickable { viewModel.onFilterTabChange(tab) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) SyndicColors.PureWhite else SyndicColors.InkMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Select option "Pribadi"/"Baru" — ikon saja, tanpa caption.
                    val isSecondaryActive = uiState.filterTab == ChatFilter.DIRECT || uiState.filterTab == ChatFilter.UNREAD
                    var dropdownExpanded by remember { mutableStateOf(false) }

                    Box {
                        Box(
                            modifier = Modifier
                                .clip(SyndicShapes.Pill)
                                .background(if (isSecondaryActive) SyndicColors.PureBlack else SyndicColors.SurfaceElevated)
                                .clickable { dropdownExpanded = true }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = "Filter Pribadi / Baru",
                                tint = if (isSecondaryActive) SyndicColors.PureWhite else SyndicColors.InkMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Pribadi", fontSize = 13.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = SyndicColors.PureBlack,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    dropdownExpanded = false
                                    viewModel.onFilterTabChange(ChatFilter.DIRECT)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Baru (Belum Dibaca)", fontSize = 13.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.FiberNew,
                                        contentDescription = null,
                                        tint = SyndicColors.PureBlack,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    dropdownExpanded = false
                                    viewModel.onFilterTabChange(ChatFilter.UNREAD)
                                }
                            )
                        }
                    }
                }

                // Jika filter GRUP aktif, tampilkan kartu "Buat Circle".
                AnimatedVisibility(
                    visible = uiState.filterTab == ChatFilter.GROUP,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxWidth()
                            .shadow(3.dp, SyndicShapes.Card)
                            .clip(SyndicShapes.Card)
                            .background(SyndicColors.PureWhite)
                            .border(1.dp, SyndicColors.Border, SyndicShapes.Card)
                            .padding(16.dp)
                    ) {
                        SyndicTextField(
                            value = uiState.newCircleName,
                            onValueChange = { viewModel.onNewCircleNameChange(it) },
                            label = "Nama Circle / Grup Baru (Maks 30 Anggota)",
                            placeholder = "cth. Inner Syndicate"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        SyndicButton(
                            text = "Buat Circle",
                            enabled = uiState.newCircleName.isNotBlank(),
                            onClick = { viewModel.createCircle() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (uiState.error != null) {
                    Text(
                        text = uiState.error!!,
                        color = SyndicColors.Silver,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (filteredCircles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (uiState.showArchived) "Tidak ada chat terarsip." else "Tidak ada chat yang ditemukan.",
                            color = SyndicColors.InkSubtle,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    val chatsListState = rememberLazyListState()
                    LazyColumn(
                        state = chatsListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        items(filteredCircles, key = { it.id }) { circle ->
                            val peer = uiState.peerMap[circle.id]
                            val lastMsg = uiState.lastMessageMap[circle.id]
                            val hasUnread = uiState.unreadMap[circle.id] == true
                            SwipeableCircleRow(
                                api = api,
                                circle = circle,
                                peerUser = peer,
                                lastMessage = lastMsg,
                                hasUnread = hasUnread,
                                onOpen = { onOpenCircle(circle) },
                                onPin = { viewModel.togglePin(circle.id) },
                                onArchive = { viewModel.toggleArchive(circle.id) },
                                onDelete = { viewModel.deleteCircle(circle.id) },
                                onPreviewStart = { previewCircle = circle },
                                onPreviewEnd = { previewCircle = null }
                            )
                            SyndicDivider()
                        }
                    }
                }
            }

            // FAB "+ Chat Baru" bergaya pill dengan shadow lembut.
            // Membuka bottom sheet daftar kontak (slide-up, bisa diperbesar), bukan pindah tab.
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .shadow(6.dp, SyndicShapes.Pill)
                    .clip(SyndicShapes.Pill)
                    .background(SyndicColors.PureBlack)
                    .clickable {
                        newChatSearch = ""
                        showNewChatSheet = true
                    }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChatBubble,
                    contentDescription = "Chat Baru",
                    tint = SyndicColors.PureWhite,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Chat Baru",
                    color = SyndicColors.PureWhite,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Overlay pratinjau chat. Muncul dengan animasi (fade + scale lembut saat
        // tap-hold) dan menghilang dengan animasi yang sama — bukan hilang mendadak.
        // Konten di belakang diblur, bukan digelapkan dengan scrim gelap pekat.
        AnimatedVisibility(
            visible = previewCircle != null,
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
            val circle = previewShown
            if (circle != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SyndicColors.PureBlack.copy(alpha = 0.18f))
                        .clickable(onClick = { previewCircle = null }),
                    contentAlignment = Alignment.Center
                ) {
                    ChatPreviewCard(
                        api = api,
                        currentUser = currentUser,
                        circle = circle
                    )
                }
            }
        }
    }

    // ---- Bottom sheet "Chat Baru" ----
    if (showNewChatSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNewChatSheet = false },
            sheetState = sheetState,
            containerColor = SyndicColors.PureWhite,
            shape = SyndicShapes.Sheet
        ) {
            NewChatSheetContent(
                api = api,
                contacts = acceptedContacts,
                search = newChatSearch,
                onSearchChange = { newChatSearch = it },
                startingChatFor = startingChatFor,
                onStartChat = { peer ->
                    startingChatFor = peer.id
                    scope.launch {
                        api.ensureDirectCircle(peer.id)
                            .onSuccess { circle ->
                                startingChatFor = null
                                showNewChatSheet = false
                                onOpenCircle(circle)
                            }
                            .onFailure { startingChatFor = null }
                    }
                }
            )
        }
    }
}

/**
 * Isi bottom sheet "Chat Baru": kolom pencarian + daftar kontak terhubung.
 * Ketuk kontak untuk membuka (atau membuat) ruang chat pribadi.
 */
@Composable
private fun NewChatSheetContent(
    api: SyndicApiClient,
    contacts: List<ContactUser>,
    search: String,
    onSearchChange: (String) -> Unit,
    startingChatFor: String?,
    onStartChat: (ContactUser) -> Unit
) {
    val filtered = contacts.filter { contact ->
        val q = search.trim()
        q.isEmpty() ||
            contact.displayName.contains(q, ignoreCase = true) ||
            contact.pin.contains(q, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            text = "CHAT BARU",
            color = SyndicColors.PureBlack,
            fontWeight = FontWeight.Black,
            fontSize = 15.sp,
            letterSpacing = 2.sp
        )
        Spacer(modifier = Modifier.height(12.dp))

        SyndicTextField(
            value = search,
            onValueChange = onSearchChange,
            label = "",
            placeholder = "Cari nama atau PIN..."
        )
        Spacer(modifier = Modifier.height(10.dp))
        SyndicDivider()

        if (filtered.isEmpty()) {
            Text(
                text = if (contacts.isEmpty()) "BELUM ADA KONTAK TERHUBUNG." else "TIDAK ADA KONTAK YANG COCOK.",
                color = SyndicColors.InkSubtle,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(filtered, key = { it.id }) { contact ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = startingChatFor == null) { onStartChat(contact) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            api = api,
                            name = contact.displayName,
                            avatarUrl = contact.avatarUrl,
                            presence = contact.presence,
                            size = 38.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.displayName,
                                color = SyndicColors.PureBlack,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                            Text(
                                text = "PIN: ${contact.pin}",
                                color = SyndicColors.InkMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                        if (startingChatFor == contact.id) {
                            androidx.compose.material3.CircularProgressIndicator(
                                color = SyndicColors.PureBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.ChatBubble,
                                contentDescription = "Mulai chat",
                                tint = SyndicColors.PureBlack,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    SyndicDivider()
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
fun ChatPreviewCard(
    api: SyndicApiClient,
    currentUser: UserProfile,
    circle: CircleItem
) {
    val peerUser = remember(circle.id) {
        circle.members.firstOrNull { it.id != currentUser.id }
    }
    val messages = remember(circle.id) {
        api.localStore.getMessages(circle.id).takeLast(6).map { msg ->
            val plainBody = if (msg.body.startsWith("[E2EE:v1]")) {
                com.jetamp.syndicate_app.data.SyndicCrypt.decryptE2EE(msg.body, circle.id)
            } else {
                msg.body
            }
            msg.copy(body = plainBody)
        }
    }

    Column(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth(0.9f)
            .shadow(12.dp, SyndicShapes.Sheet)
            .clip(SyndicShapes.Sheet)
            .background(SyndicColors.PureWhite)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UserAvatar(
                api = api,
                name = peerUser?.displayName ?: circle.name,
                avatarUrl = peerUser?.avatarUrl,
                presence = peerUser?.presence ?: "offline",
                size = 40.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peerUser?.displayName ?: circle.name,
                    color = SyndicColors.PureBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = "PIN: ${peerUser?.pin ?: "-"}",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (messages.isEmpty()) {
            Text(
                text = "Belum ada pesan dalam percakapan ini.",
                color = SyndicColors.InkSubtle,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            // Area pesan memakai latar "background chat" yang sama dengan ruang chat,
            // sehingga pratinjau terasa seperti cuplikan percakapan asli.
            val areaHeight = (messages.size.coerceIn(1, 6) * 48 + 24).dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(areaHeight)
                    .clip(RoundedCornerShape(16.dp))
            ) {
                SyndicLuxuryChatBackground {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        messages.forEach { msg ->
                            val isMine = msg.senderId == currentUser.id
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 280.dp)
                                        .background(
                                            color = if (isMine) Color(0xFF27272A) else Color(0xFFF1F5F9),
                                            shape = SyndicShapes.Bubble
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = msg.body,
                                        color = if (isMine) SyndicColors.PureWhite else SyndicColors.PureBlack,
                                        fontSize = 12.5.sp,
                                        maxLines = 3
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
