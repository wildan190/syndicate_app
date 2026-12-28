package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.ensureDirectCircle
import com.jetamp.syndicate_app.data.roomType
import com.jetamp.syndicate_app.data.sendMessage
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
import kotlinx.coroutines.launch

@Composable
fun FeedShareDialog(
    api: SyndicApiClient,
    currentUser: UserProfile,
    post: FeedItem,
    contactsList: List<ContactItem>,
    onDismiss: () -> Unit,
    onOpenDirectChat: (CircleItem) -> Unit,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var shareSearch by remember { mutableStateOf("") }
    val filteredContacts = contactsList.filter { contact ->
        val peer = if (contact.requester.id == currentUser.id) contact.recipient else contact.requester
        val q = shareSearch.trim()
        q.isEmpty() || peer.displayName.contains(q, ignoreCase = true) || peer.pin.contains(q, ignoreCase = true)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(10.dp, SyndicShapes.Sheet)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.PureWhite)
                .padding(16.dp)
        ) {
            Text(
                text = "BAGIKAN KE KONTAK",
                color = SyndicColors.PureBlack,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 1.5.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "\"${post.content.take(80)}\"",
                color = SyndicColors.InkMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(12.dp))

            SyndicTextField(
                value = shareSearch,
                onValueChange = { shareSearch = it },
                label = "",
                placeholder = "Cari nama atau PIN..."
            )
            Spacer(modifier = Modifier.height(10.dp))
            SyndicDivider()

            if (filteredContacts.isEmpty()) {
                Text(
                    text = if (contactsList.isEmpty()) "BELUM ADA KONTAK DITERIMA." else "TIDAK ADA KONTAK YANG COCOK.",
                    color = SyndicColors.InkSubtle,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(filteredContacts, key = { it.id }) { contact ->
                        val peer = if (contact.requester.id == currentUser.id) {
                            contact.recipient
                        } else {
                            contact.requester
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        api.ensureDirectCircle(peer.id, fallbackPeer = peer)
                                            .onSuccess { circle ->
                                                val sharedText =
                                                    "Dibagikan dari ${post.authorDisplayName} (${post.authorPin}):\n\"${post.content}\""
                                                api.sendMessage(circle.roomType(), circle.id, sharedText)
                                                onDismiss()
                                                onOpenDirectChat(circle)
                                            }
                                            .onFailure {
                                                onError(it.message ?: "Gagal membagikan")
                                                onDismiss()
                                            }
                                    }
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(
                                api = api,
                                name = peer.displayName,
                                avatarUrl = peer.avatarUrl,
                                presence = peer.presence,
                                size = 34.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.displayName,
                                    color = SyndicColors.PureBlack,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "PIN: ${peer.pin}",
                                    color = SyndicColors.InkMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                            SyndicShareRelayIcon(color = SyndicColors.PureBlack)
                        }
                        SyndicDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            SyndicOutlinedButton(
                text = "BATAL",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
