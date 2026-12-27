package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField

@Composable
fun FeedCreatorBox(
    api: SyndicApiClient,
    currentUser: UserProfile,
    contactsList: List<ContactItem>,
    draft: String,
    onDraftChange: (String) -> Unit,
    errorMsg: String?,
    onPublish: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .shadow(12.dp, SyndicShapes.Card)
            .clip(SyndicShapes.Card)
            .background(SyndicColors.GlassStrong)
            .border(1.dp, SyndicColors.GlassBorder, SyndicShapes.Card)
            .padding(16.dp)
    ) {
        SyndicTextField(
            value = draft,
            onValueChange = onDraftChange,
            label = "Buat Momen (Maks 250 Karakter)",
            placeholder = "Ketik update... gunakan @ untuk mention kontak",
            singleLine = false
        )
        Spacer(modifier = Modifier.height(4.dp))

        val lastWord = draft.substringAfterLast(" ", draft)
        val showMentionDropdown = lastWord.startsWith("@") && lastWord.length >= 1
        val mentionQuery = if (showMentionDropdown) lastWord.removePrefix("@").trim() else ""

        val suggestedContacts = if (showMentionDropdown) {
            contactsList.filter { contact ->
                val peer = if (contact.requester.id == currentUser.id) contact.recipient else contact.requester
                mentionQuery.isEmpty() ||
                    peer.displayName.contains(mentionQuery, ignoreCase = true) ||
                    peer.pin.contains(mentionQuery, ignoreCase = true)
            }
        } else emptyList()

        AnimatedVisibility(
            visible = showMentionDropdown && suggestedContacts.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SyndicShapes.Card)
                    .background(SyndicColors.Glass)
                    .border(1.dp, SyndicColors.GlassBorder, SyndicShapes.Card)
            ) {
                Text(
                    text = "MENTION KONTAK (@):",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
                suggestedContacts.take(4).forEach { contact ->
                    val peer = if (contact.requester.id == currentUser.id) contact.recipient else contact.requester
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val prefix = draft.substringBeforeLast("@")
                                onDraftChange("$prefix@${peer.displayName} ")
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            api = api,
                            name = peer.displayName,
                            avatarUrl = peer.avatarUrl,
                            presence = peer.presence,
                            size = 28.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "@${peer.displayName}",
                            color = SyndicColors.Ice,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "(${peer.pin})",
                            color = SyndicColors.InkMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    SyndicDivider()
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${draft.length}/250",
                color = SyndicColors.InkSubtle,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        SyndicButton(
            text = "Bagikan",
            enabled = draft.isNotBlank(),
            onClick = onPublish,
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMsg != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = errorMsg, color = SyndicColors.BorderStrong, fontSize = 11.sp)
        }
    }
}
