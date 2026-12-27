package com.jetamp.syndicate_app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.draftDirectCircle
import com.jetamp.syndicate_app.data.findCachedDirectCircle
import com.jetamp.syndicate_app.data.roomType
import com.jetamp.syndicate_app.ui.components.SwipeableCircleRow
import com.jetamp.syndicate_app.ui.components.SyndicLuxuryChatBackground
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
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
    onPreviewChange: (CircleItem?) -> Unit = {},
    refreshKey: Int = 0
) {
    var previewCircle by remember { mutableStateOf<CircleItem?>(null) }
    // Bottom sheet "Chat Baru": daftar kontak + kolom pencarian, slide-up & bisa diperbesar.
    var showNewChatSheet by remember { mutableStateOf(false) }
    var newChatSearch by remember { mutableStateOf("") }
    var pendingDeleteCircle by remember { mutableStateOf<CircleItem?>(null) }
    var expandedChatSections by remember { mutableStateOf(setOf("private")) }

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

    // Laporkan circle yang sedang dipratinjau ke induk (MainRoot). MainRoot yang
    // menerapkan satu blur untuk seluruh layar + merender kartu pratinjau di atasnya.
    LaunchedEffect(previewCircle) {
        onPreviewChange(previewCircle)
    }

    LaunchedEffect(refreshKey) {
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

    val searchMatchedCircles = uiState.circles.filter { circle ->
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

        matchesSearch
    }
    val unreadCircles = searchMatchedCircles.filter { !it.isArchived && uiState.unreadMap[it.id] == true }
    val privateCircles = searchMatchedCircles.filter {
        !it.isArchived && (it.kind == "direct" || it.memberCount <= 2)
    }
    val groupCircles = searchMatchedCircles.filter {
        !it.isArchived && !(it.kind == "direct" || it.memberCount <= 2)
    }
    val archivedCircles = searchMatchedCircles.filter { it.isArchived }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // Konten utama. Blur pratinjau ditangani di MainRoot sebagai SATU lapisan
        // untuk seluruh layar, sehingga di sini tidak ada blur per-elemen (yang
        // tadinya memunculkan garis batas).
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 108.dp)
                ) {
                    item(key = "section_private") {
                        ChatSectionHeader(
                            title = "PRIBADI",
                            count = privateCircles.size,
                            icon = Icons.Default.Person,
                            expanded = "private" in expandedChatSections,
                            onClick = { expandedChatSections = toggleChatSection(expandedChatSections, "private") }
                        )
                    }
                    if ("private" in expandedChatSections) {
                        if (privateCircles.isEmpty()) {
                            item(key = "empty_private") { EmptyChatSection("Belum ada chat pribadi") }
                        } else {
                            chatRows("private", privateCircles, api, currentUser, uiState.peerMap, uiState.lastMessageMap, uiState.unreadMap,
                                onOpenCircle, { viewModel.togglePin(it) }, { viewModel.toggleArchive(it) }, { pendingDeleteCircle = it },
                                { previewCircle = it })
                        }
                    }

                    item(key = "section_unread") {
                        ChatSectionHeader(
                            title = "BELUM DIBACA",
                            count = unreadCircles.size,
                            icon = Icons.Default.DoneAll,
                            expanded = "unread" in expandedChatSections,
                            unread = true,
                            onClick = { expandedChatSections = toggleChatSection(expandedChatSections, "unread") }
                        )
                    }
                    if ("unread" in expandedChatSections) {
                        if (unreadCircles.isEmpty()) {
                            item(key = "empty_unread") { EmptyChatSection("Tidak ada pesan belum dibaca") }
                        } else {
                            chatRows("unread", unreadCircles, api, currentUser, uiState.peerMap, uiState.lastMessageMap, uiState.unreadMap,
                                onOpenCircle, { viewModel.togglePin(it) }, { viewModel.toggleArchive(it) }, { pendingDeleteCircle = it },
                                { previewCircle = it })
                        }
                    }

                    item(key = "section_groups") {
                        ChatSectionHeader(
                            title = "GRUP",
                            count = groupCircles.size,
                            icon = Icons.Default.People,
                            expanded = "groups" in expandedChatSections,
                            onClick = { expandedChatSections = toggleChatSection(expandedChatSections, "groups") }
                        )
                    }
                    if ("groups" in expandedChatSections) {
                        item(key = "create_group") {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                    .fillMaxWidth().clip(SyndicShapes.Card)
                                    .background(Color(0xFF101D30)).padding(14.dp)
                            ) {
                                SyndicTextField(
                                    value = uiState.newCircleName,
                                    onValueChange = { viewModel.onNewCircleNameChange(it) },
                                    label = "Nama grup",
                                    placeholder = "Buat grup baru"
                                )
                                Spacer(Modifier.height(10.dp))
                                SyndicButton(
                                    text = "Buat Grup",
                                    enabled = uiState.newCircleName.isNotBlank(),
                                    onClick = { viewModel.createCircle() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (groupCircles.isEmpty()) {
                            item(key = "empty_groups") { EmptyChatSection("Belum ada grup") }
                        } else {
                            chatRows("groups", groupCircles, api, currentUser, uiState.peerMap, uiState.lastMessageMap, uiState.unreadMap,
                                onOpenCircle, { viewModel.togglePin(it) }, { viewModel.toggleArchive(it) }, { pendingDeleteCircle = it },
                                { previewCircle = it })
                        }
                    }

                    item(key = "section_archive") {
                        ChatSectionHeader(
                            title = "ARSIP",
                            count = archivedCircles.size,
                            icon = Icons.Default.Archive,
                            expanded = "archive" in expandedChatSections,
                            onClick = { expandedChatSections = toggleChatSection(expandedChatSections, "archive") }
                        )
                    }
                    if ("archive" in expandedChatSections) {
                        if (archivedCircles.isEmpty()) {
                            item(key = "empty_archive") { EmptyChatSection("Arsip masih kosong") }
                        } else {
                            chatRows("archive", archivedCircles, api, currentUser, uiState.peerMap, uiState.lastMessageMap, uiState.unreadMap,
                                onOpenCircle, { viewModel.togglePin(it) }, { viewModel.toggleArchive(it) }, { pendingDeleteCircle = it },
                                { previewCircle = it })
                        }
                    }
                    uiState.error?.let { errorMessage ->
                        item(key = "chats_error") {
                            Text(errorMessage, color = SyndicColors.Silver, fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                        }
                    }
                }
            }

            // FAB "+ Chat Baru" bergaya pill dengan shadow lembut.
            // Membuka bottom sheet daftar kontak (slide-up, bisa diperbesar), bukan pindah tab.
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Keep the action comfortably above the floating navigation pill.
                    .padding(end = 20.dp, bottom = 112.dp)
                    .shadow(6.dp, SyndicShapes.Pill)
                    .clip(SyndicShapes.Pill)
                    .background(SyndicColors.Accent)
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
                onStartChat = { peer ->
                    val existingCircle = uiState.circles.firstOrNull { circle ->
                        circle.kind == "direct" && uiState.peerMap[circle.id]?.id == peer.id
                    } ?: api.findCachedDirectCircle(peer.id)

                    showNewChatSheet = false
                    onOpenCircle(
                        existingCircle?.let { existing ->
                            if (existing.members.any { it.id == peer.id }) existing
                            else existing.copy(members = listOf(peer))
                        } ?: draftDirectCircle(peer)
                    )
                }
            )
        }
    }

    pendingDeleteCircle?.let { circle ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCircle = null },
            title = { Text("Hapus seluruh percakapan?") },
            text = {
                Text(
                    if (circle.kind.equals("direct", ignoreCase = true)) {
                        "Chat dengan ${circle.name} akan disembunyikan hanya di perangkat ini. Pesan dan foto yang tersimpan lokal tetap ada; lawan chat tidak terpengaruh."
                    } else {
                        "Grup ${circle.name} dan seluruh percakapannya akan dihapus untuk semua anggota."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCircle(circle.id)
                        pendingDeleteCircle = null
                    }
                ) {
                    Text("Ya, hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCircle = null }) {
                    Text("Tidak")
                }
            }
        )
    }


}

private fun toggleChatSection(current: Set<String>, key: String): Set<String> =
    if (key in current) current - key else current + key

@Composable
private fun ChatSectionHeader(
    title: String,
    count: Int,
    icon: ImageVector,
    expanded: Boolean,
    unread: Boolean = false,
    onClick: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (expanded) "Tutup $title" else "Buka $title",
                tint = SyndicColors.MutedIce,
                modifier = Modifier.size(19.dp)
            )
            Icon(icon, null, tint = SyndicColors.MutedIce, modifier = Modifier.size(17.dp))
            Text(
                text = title,
                color = SyndicColors.MutedIce,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                modifier = Modifier.weight(1f)
            )
            Text("($count)", color = SyndicColors.MutedIce, fontSize = 12.sp)
            if (unread && count > 0) {
                Box(
                    Modifier.size(28.dp).clip(SyndicShapes.Pill).background(SyndicColors.Accent),
                    contentAlignment = Alignment.Center
                ) { Text("$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = SyndicColors.MutedIce,
                modifier = Modifier.size(20.dp)
            )
        }
        SyndicDivider()
    }
}

@Composable
private fun EmptyChatSection(message: String) {
    Text(
        text = message,
        color = SyndicColors.InkSubtle,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 54.dp, vertical = 14.dp)
    )
}

private fun LazyListScope.chatRows(
    sectionKey: String,
    circles: List<CircleItem>,
    api: SyndicApiClient,
    currentUser: UserProfile,
    peerMap: Map<String, ContactUser>,
    lastMessageMap: Map<String, com.jetamp.syndicate_app.data.MessageItem>,
    unreadMap: Map<String, Boolean>,
    onOpen: (CircleItem) -> Unit,
    onPin: (String) -> Unit,
    onArchive: (String) -> Unit,
    onDelete: (CircleItem) -> Unit,
    onPreview: (CircleItem?) -> Unit
) {
    items(circles, key = { "${sectionKey}_${it.id}" }) { circle ->
        Box(
            modifier = Modifier.holdToPreview(
                key = "${sectionKey}_${circle.id}",
                onStart = { onPreview(circle) },
                onEnd = { onPreview(null) }
            )
        ) {
            SwipeableCircleRow(
                api = api,
                circle = circle,
                currentUserId = currentUser.id,
                peerUser = peerMap[circle.id],
                lastMessage = lastMessageMap[circle.id],
                hasUnread = unreadMap[circle.id] == true,
                onOpen = { onOpen(circle) },
                onPin = { onPin(circle.id) },
                onArchive = { onArchive(circle.id) },
                onDelete = { onDelete(circle) }
            )
        }
        SyndicDivider()
    }
}

/**
 * Layar daftar chat terarsip: ruang yang disembunyikan dari daftar chat utama.
 * Aksi per baris memakai gesture yang sama dengan daftar utama — geser untuk
 * pin/hapus, dan aksi arsip pada baris ini berarti "KELUARKAN DARI ARSIP"
 * (toggle arsip kembali ke daftar utama).
 */
@Composable
private fun ArchivedChatsScreen(
    api: SyndicApiClient,
    currentUser: UserProfile,
    circles: List<CircleItem>,
    peerMap: Map<String, ContactUser>,
    lastMessageMap: Map<String, com.jetamp.syndicate_app.data.MessageItem>,
    unreadMap: Map<String, Boolean>,
    onBack: () -> Unit,
    onOpen: (CircleItem) -> Unit,
    onUnarchive: (String) -> Unit,
    onPin: (String) -> Unit,
    onDeleteRoom: (String) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<CircleItem?>(null) }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.PureWhite)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali",
                    tint = SyndicColors.PureBlack,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "CHAT ARSIP",
                    color = SyndicColors.PureBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    letterSpacing = 1.8.sp
                )
                Text(
                    text = "${circles.size} RUANG TERARSIP",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(SyndicShapes.Pill)
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "SELESAI",
                    color = SyndicColors.PureBlack,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }
        }
        SyndicDivider()

        Text(
            text = "Geser baris ke arah arsip untuk mengembalikan chat ke daftar utama.",
            color = SyndicColors.InkSubtle,
            fontSize = 11.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (circles.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada chat yang diarsipkan.",
                    color = SyndicColors.InkSubtle,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(circles, key = { it.id }) { circle ->
                    SwipeableCircleRow(
                        api = api,
                        circle = circle,
                        currentUserId = currentUser.id,
                        peerUser = peerMap[circle.id],
                        lastMessage = lastMessageMap[circle.id],
                        hasUnread = unreadMap[circle.id] == true,
                        onOpen = { onOpen(circle) },
                        onPin = { onPin(circle.id) },
                        // Toggle arsip pada layar ini = pulihkan ke daftar utama.
                        onArchive = { onUnarchive(circle.id) },
                        onDelete = { pendingDelete = circle },
                        onPreviewStart = {},
                        onPreviewEnd = {}
                    )
                    SyndicDivider()
                }
            }
        }
    }

    pendingDelete?.let { circle ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Hapus seluruh percakapan?") },
            text = {
                Text(
                    if (circle.kind.equals("direct", ignoreCase = true)) {
                        "Chat dengan ${circle.name} akan disembunyikan hanya di perangkat ini. Pesan dan foto yang tersimpan lokal tetap ada; lawan chat tidak terpengaruh."
                    } else {
                        "Grup ${circle.name} dan seluruh percakapannya akan dihapus untuk semua anggota."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteRoom(circle.id)
                        pendingDelete = null
                    }
                ) {
                    Text("Ya, hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Tidak")
                }
            }
        )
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
                            .clickable { onStartChat(contact) }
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
                        Icon(
                            imageVector = Icons.Default.ChatBubble,
                            contentDescription = "Mulai chat",
                            tint = SyndicColors.PureBlack,
                            modifier = Modifier.size(18.dp)
                        )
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
        api.localStore.getMessages(circle.roomType(), circle.id).takeLast(6).map { msg ->
            val plainBody = com.jetamp.syndicate_app.data.SyndicCrypt.decryptE2EE(msg.body, circle.id)
            msg.copy(body = plainBody)
        }
    }

    // Borderless: tanpa border dan tanpa shadow
    Column(
        modifier = Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth(0.96f)
            .aspectRatio(3f / 4f) // rasio tetap 3:4 (lebar : tinggi)
            .clip(SyndicShapes.Sheet)
            .background(SyndicColors.PureWhite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(
                api = api,
                name = peerUser?.displayName ?: circle.name,
                avatarUrl = peerUser?.avatarUrl,
                presence = peerUser?.presence ?: "offline",
                size = 40.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = peerUser?.displayName ?: circle.name,
                color = SyndicColors.PureBlack,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            SyndicLuxuryChatBackground {
                if (messages.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Belum ada pesan dalam percakapan ini.",
                            color = SyndicColors.InkSubtle,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    // reverseLayout: pesan terbaru selalu terlihat di bawah
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        reverseLayout = true,
                        userScrollEnabled = false,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages.asReversed()) { msg ->
                            val isMine = msg.senderId == currentUser.id
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                            ) {
                                Text(
                                    text = msg.body,
                                    color = if (isMine) SyndicColors.PureWhite else SyndicColors.PureBlack,
                                    fontSize = 13.sp,
                                    maxLines = 3,
                                    modifier = Modifier
                                        .widthIn(max = 280.dp)
                                        .background(
                                            color = if (isMine) Color(0xFF27272A) else Color(0xFFF1F5F9),
                                            shape = SyndicShapes.Bubble
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Gesture tahan untuk pratinjau: tampil selama jari menempel,
 * hilang hanya saat jari diangkat.
 */
private fun Modifier.holdToPreview(
    key: Any,
    onStart: () -> Unit,
    onEnd: () -> Unit
): Modifier = composed {
    val start by rememberUpdatedState(onStart)
    val end by rememberUpdatedState(onEnd)

    // Key hanya id, jadi refresh data tidak me-restart gesture
    pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)

            // Batal jika jari diangkat atau bergeser sebelum batas long press
            val batal = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) break
                }
                true
            } ?: false

            if (!batal) {
                try {
                    start()
                    // Kunci sentuhan sampai semua jari benar-benar diangkat
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                } finally {
                    end()
                }
            }
        }
    }
}
