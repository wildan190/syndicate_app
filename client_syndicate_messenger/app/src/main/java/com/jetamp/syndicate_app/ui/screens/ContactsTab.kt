@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.jetamp.syndicate_app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.draftDirectCircle
import com.jetamp.syndicate_app.data.findCachedDirectCircle
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.theme.SyndicPresenceDot
import com.jetamp.syndicate_app.ui.theme.SyndicSectionHeader
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
import com.jetamp.syndicate_app.ui.viewmodel.ContactsViewModel
import com.jetamp.syndicate_app.ui.viewmodel.ContactsViewModelFactory

@Composable
fun ContactsTab(
    api: SyndicApiClient,
    currentUser: UserProfile,
    onOpenDirectChat: (CircleItem) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val viewModel: ContactsViewModel = viewModel(
        key = "contacts_${currentUser.id}",
        factory = ContactsViewModelFactory(api, currentUser)
    )
    val uiState by viewModel.uiState.collectAsState()

    var selectedContactItem by remember { mutableStateOf<ContactItem?>(null) }

    val pendingIncoming = uiState.contacts.filter { it.status == "pending" && it.recipient.id == currentUser.id }
    val connectedAndBlocked = uiState.contacts.filter { it.status == "accepted" || it.status == "blocked" }
    val contactQuery = uiState.contactSearchQuery.trim()
    val filteredConnected = if (contactQuery.isEmpty()) {
        connectedAndBlocked
    } else {
        connectedAndBlocked.filter { item ->
            val peer = if (item.requester.id == currentUser.id) item.recipient else item.requester
            peer.displayName.contains(contactQuery, ignoreCase = true) ||
                peer.pin.contains(contactQuery, ignoreCase = true)
        }
    }

    val contactsListState = rememberLazyListState()
    LazyColumn(
        state = contactsListState,
        modifier = Modifier
            .fillMaxSize()
            // Padding inset diterapkan SEBELUM background agar area yang tersisa
            // (di atas keyboard/nav bar) saja yang dicat putih; tidak ada lagi
            // strip putih menempel pada IME.
            .navigationBarsPadding()
            .imePadding()
            .background(Color.Transparent),
        contentPadding = PaddingValues(bottom = 108.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp)
                    .shadow(12.dp, SyndicShapes.Card)
                    .clip(SyndicShapes.Card)
                    .background(Color(0xFF12233A))
                    .padding(horizontal = 18.dp, vertical = 20.dp)
            ) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = (-20).dp)
                        .size(104.dp).background(Color(0x241B8CFF), SyndicShapes.Pill)
                )
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 18.dp)
                        .size(56.dp).background(Color(0x323D6EDB), SyndicShapes.Pill)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "KODE KONTAK",
                            color = Color(0xFF82BFFF),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp
                        )
                        Spacer(modifier = Modifier.height(7.dp))
                        Text(
                            text = currentUser.pin,
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Black,
                            fontSize = 25.sp,
                            letterSpacing = 3.5.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Bagikan kode ini agar teman bisa menemukanmu", color = SyndicColors.MutedIce, fontSize = 10.sp)
                    }
                    SyndicOutlinedButton(
                        text = "SALIN PIN",
                        onClick = { clipboard.setText(AnnotatedString(currentUser.pin)) }
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .padding(16.dp)
            ) {
                SyndicTextField(
                    value = uiState.pinQuery,
                    onValueChange = { viewModel.onPinQueryChange(it) },
                    label = "Tambah Kontak via PIN (8 Karakter)",
                    placeholder = "cth. A1B2C3D4"
                )

                // Tombol selalu tampil agar user bisa mencari PIN lagi kapan saja (termasuk
                // setelah hasil sebelumnya muncul). Aktif hanya saat 8 karakter terisi.
                Spacer(modifier = Modifier.height(8.dp))
                SyndicButton(
                    text = if (uiState.isLoading) "MENCARI..." else "CARI PIN",
                    onClick = { if (uiState.pinQuery.length == 8) viewModel.lookupPin() },
                    enabled = !uiState.isLoading,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.lookupResult != null) {
                    val found = uiState.lookupResult!!
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(3.dp, SyndicShapes.Card)
                            .clip(SyndicShapes.Card)
                            .background(SyndicColors.GlassStrong)
                            .border(1.dp, SyndicColors.GlassBorder, SyndicShapes.Card)
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            UserAvatar(
                                api = api,
                                name = found.displayName,
                                avatarUrl = found.avatarUrl,
                                presence = found.presence,
                                size = 36.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = found.displayName,
                                    color = SyndicColors.Ice,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "PIN: ${found.pin}",
                                    color = SyndicColors.InkMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                            SyndicPresenceDot(found.presence)
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        SyndicButton(
                            text = "KIRIM PERMINTAAN",
                            onClick = { viewModel.requestContact() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (uiState.statusMsg != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = uiState.statusMsg!!,
                        color = SyndicColors.Ice,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
            SyndicDivider()
        }

        if (pendingIncoming.isNotEmpty()) {
            item {
                SyndicSectionHeader(
                    title = "PERMINTAAN MASUK",
                    trailing = "${pendingIncoming.size}"
                )
            }
            items(pendingIncoming, key = { it.id }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(
                        api = api,
                        name = item.requester.displayName,
                        avatarUrl = item.requester.avatarUrl,
                        presence = item.requester.presence,
                        size = 42.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.requester.displayName,
                            color = SyndicColors.Ice,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "PIN: ${item.requester.pin}",
                            color = SyndicColors.MutedIce,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    SyndicButton(
                        text = "TERIMA",
                        onClick = { viewModel.acceptContact(item.id) }
                    )
                }
                SyndicDivider()
            }
        }

        // Long Press Selected Contact Icon-Only Action Bar (No text header)
        if (selectedContactItem != null) {
            val sel = selectedContactItem!!
            val isBlocked = sel.status == "blocked"

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .shadow(6.dp, SyndicShapes.Pill)
                        .clip(SyndicShapes.Pill)
                        .background(SyndicColors.GlassStrong)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Block / Unblock Icon
                        Box(
                            modifier = Modifier
                                .clickable {
                                    if (isBlocked) viewModel.unblockContact(sel.id) else viewModel.blockContact(sel.id)
                                    selectedContactItem = null
                                }
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isBlocked) Icons.Default.LockOpen else Icons.Default.Block,
                                contentDescription = if (isBlocked) "Buka Blokir" else "Blokir",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Delete Icon (Red Trash)
                        Box(
                            modifier = Modifier
                                .clickable {
                                    viewModel.deleteContact(sel.id)
                                    selectedContactItem = null
                                }
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Close Icon
                        Box(
                            modifier = Modifier
                                .clickable { selectedContactItem = null }
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup",
                                tint = Color.LightGray,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .padding(16.dp)
            ) {
                SyndicTextField(
                    value = uiState.contactSearchQuery,
                    onValueChange = { viewModel.onContactSearchChange(it) },
                    label = "Cari Kontak Terhubung (Nama / PIN)",
                    placeholder = "Ketik untuk menyaring kontak..."
                )
            }
        }

        item {
            SyndicSectionHeader(
                title = "KONTAK TERHUBUNG",
                trailing = if (contactQuery.isEmpty()) {
                    "${connectedAndBlocked.size} KONTRIBUTOR"
                } else {
                    "${filteredConnected.size}/${connectedAndBlocked.size} COCOK"
                }
            )
        }

        if (connectedAndBlocked.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "BELUM ADA KONTAK. TAMBAHKAN VIA PIN DI ATAS.",
                        color = SyndicColors.InkSubtle,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        } else if (filteredConnected.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "TIDAK ADA KONTAK YANG COCOK DENGAN \"${contactQuery.uppercase()}\".",
                        color = SyndicColors.InkSubtle,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            items(filteredConnected, key = { it.id }) { item ->
                val peer = if (item.requester.id == currentUser.id) item.recipient else item.requester
                val isBlocked = item.status == "blocked"
                val isSelected = selectedContactItem?.id == item.id

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            when {
                                isSelected -> Color(0xE0335678)
                                isBlocked -> SyndicColors.Glass
                                else -> SyndicColors.GlassStrong
                            }
                        )
                        .combinedClickable(
                            onLongClick = { selectedContactItem = item },
                            onClick = {
                                if (selectedContactItem != null) {
                                    selectedContactItem = null
                                } else if (!isBlocked) {
                                    val cached = api.findCachedDirectCircle(peer.id)
                                    onOpenDirectChat(cached ?: draftDirectCircle(peer))
                                }
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(
                        api = api,
                        name = peer.displayName,
                        avatarUrl = peer.avatarUrl,
                        presence = if (isBlocked) "offline" else peer.presence,
                        size = 40.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = peer.displayName,
                                color = if (isBlocked) SyndicColors.MutedIce else SyndicColors.Ice,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            if (isBlocked) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "[TERBLOKIR]",
                                    color = SyndicColors.InkSubtle,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = "PIN: ${peer.pin}",
                            color = SyndicColors.MutedIce,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }

                    if (!isBlocked) {
                        SyndicPresenceDot(peer.presence)
                    } else if (item.blockedById == currentUser.id) {
                        SyndicOutlinedButton(
                            text = "BUKA BLOKIR",
                            onClick = { viewModel.unblockContact(item.id) }
                        )
                    } else {
                        Text(
                            text = "DIBLOKIR",
                            color = SyndicColors.InkSubtle,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }
                SyndicDivider()
            }
        }
    }
}
