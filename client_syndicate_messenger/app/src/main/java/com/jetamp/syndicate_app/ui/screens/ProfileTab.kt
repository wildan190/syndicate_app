package com.jetamp.syndicate_app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.net.Uri
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jetamp.syndicate_app.BuildConfig
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.clearAvatar
import com.jetamp.syndicate_app.data.downloadAvatarToLocal
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.updatePrivacyExceptions
import com.jetamp.syndicate_app.data.updateProfile
import com.jetamp.syndicate_app.data.uploadMedia
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicMonogram
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.theme.SyndicPresenceBadge
import com.jetamp.syndicate_app.ui.theme.SyndicSectionHeader
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
import com.jetamp.syndicate_app.ui.theme.syndicSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Resolusi bitmap hasil crop foto profil (persegi). */
private const val AVATAR_OUT_PX = 720f

/**
 * Halaman Profil — ditulis ulang total: kartu identitas yang rapi, penyuntingan foto
 * (crop + zoom + putar) dan opsi hapus foto. Decode gambar dilakukan di background
 * agar tidak ada jank saat masuk halaman.
 */
@Composable
fun ProfileTab(
    api: SyndicApiClient,
    currentUser: UserProfile,
    onProfileUpdated: (UserProfile) -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember(currentUser.id) { mutableStateOf(currentUser.displayName) }
    var bioStatus by remember(currentUser.id) { mutableStateOf(currentUser.bioStatus) }
    var presence by remember(currentUser.id) { mutableStateOf(currentUser.presence) }
    var avatarUrl by remember(currentUser.id) { mutableStateOf(currentUser.avatarUrl) }
    var avatarFile by remember { mutableStateOf<File?>(null) }
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var savingProfile by remember { mutableStateOf(false) }
    var removingPhoto by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    // Foto yang baru dipilih, lalu dikirim ke dialog penyunting.
    var editorBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    // Menu aksi foto, dipicu dari ikon kamera pada avatar.
    var showPhotoMenu by remember { mutableStateOf(false) }

    // Setelan privacy
    var readReceipts by remember(currentUser.id) { mutableStateOf(currentUser.readReceiptsEnabled) }
    var bioPrivacy by remember(currentUser.id) { mutableStateOf(currentUser.bioPrivacy) }
    var presencePrivacy by remember(currentUser.id) { mutableStateOf(currentUser.presencePrivacy) }
    var lastSeenPrivacy by remember(currentUser.id) { mutableStateOf(currentUser.lastSeenPrivacy) }
    var exceptions by remember(currentUser.id) {
        mutableStateOf(
            mapOf(
                "bio" to (currentUser.privacyExceptions["bio"]?.toSet() ?: emptySet<String>()),
                "presence" to (currentUser.privacyExceptions["presence"]?.toSet() ?: emptySet<String>()),
                "last_seen" to (currentUser.privacyExceptions["last_seen"]?.toSet() ?: emptySet<String>())
            )
        )
    }
    var acceptedContacts by remember { mutableStateOf<List<ContactUser>>(emptyList()) }

    // Dialog Presensi (radio tunggal) & Dialog Privasi (radio + pengecualian kontak).
    var showPresenceDialog by remember { mutableStateOf(false) }
    var pendingPresence by remember { mutableStateOf(presence) }
    var privacyDialogField by remember { mutableStateOf<String?>(null) }
    var pendingPrivacyValue by remember { mutableStateOf("") }
    var pendingExceptions by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Baseline identitas untuk auto-save saat kolom ditinggalkan (onFocusChanged).
    var savedName by remember(currentUser.id) { mutableStateOf(currentUser.displayName) }
    var savedBio by remember(currentUser.id) { mutableStateOf(currentUser.bioStatus) }
    var nameFocused by remember { mutableStateOf(false) }
    var bioFocused by remember { mutableStateOf(false) }

    LaunchedEffect(currentUser.id) {
        api.listContacts().onSuccess { list ->
            acceptedContacts = list
                .filter { it.status == "accepted" }
                .map { if (it.requester.id == currentUser.id) it.recipient else it.requester }
                .filter { it.id != currentUser.id }
                .distinctBy { it.id }
        }
    }

    // Unduh foto profil ke berkas lokal (IO), lalu set state.
    LaunchedEffect(avatarUrl) {
        val url = avatarUrl
        if (!url.isNullOrBlank()) {
            api.downloadAvatarToLocal(url).onSuccess { avatarFile = it }
        }
    }

    // Decode bitmap di background + downsampling: mencegah decode foto besar di main thread.
    val avatarBitmap by produceState<Bitmap?>(initialValue = null, avatarFile?.absolutePath) {
        val file = avatarFile
        value = if (file == null) null else withContext(Dispatchers.IO) {
            decodeFileDownsampled(file.absolutePath, 640)
        }
    }
    val avatarImage = remember(avatarBitmap) { avatarBitmap?.asImageBitmap() }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                editorBitmap = withContext(Dispatchers.IO) { decodeUriDownsampled(context, uri, 1600) }
                if (editorBitmap == null) statusMsg = "Gagal membaca foto yang dipilih."
            }
        }
    }

    val presences = listOf(
        "available" to "TERSEDIA",
        "busy" to "BUSY (DND)",
        "away" to "AWAY",
        "brb" to "BE RIGHT BACK"
    )

    fun uploadCropped(cropped: Bitmap) {
        scope.launch {
            statusMsg = "Mengunggah foto profil..."
            savingProfile = true
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val out = File(context.cacheDir, "avatar_crop_${System.currentTimeMillis()}.jpg")
                    out.outputStream().use { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    out
                }
                val uploaded = api.uploadMedia(file, "avatar.jpg", "image/jpeg").getOrThrow()
                val updated = api.updateProfile(
                    displayName.trim(),
                    bioStatus.trim(),
                    presence,
                    avatarUrl = uploaded.mediaUrl
                ).getOrThrow()
                avatarFile = file
                avatarUrl = updated.avatarUrl
                onProfileUpdated(updated)
            }.onSuccess {
                statusMsg = "Foto profil berhasil diperbarui."
            }.onFailure {
                statusMsg = "Gagal unggah foto: ${it.message}"
            }
            savingProfile = false
        }
    }

    fun removeAvatar() {
        scope.launch {
            removingPhoto = true
            statusMsg = "Menghapus foto profil..."
            api.clearAvatar()
                .onSuccess { updated ->
                    avatarFile = null
                    avatarUrl = null
                    onProfileUpdated(updated)
                    statusMsg = "Foto profil dihapus."
                }
                .onFailure { statusMsg = "Gagal menghapus foto: ${it.message}" }
            removingPhoto = false
        }
    }

    /** Simpan perubahan profil (auto-save). Nilai default = state terkini. */
    fun saveProfile(
        name: String = displayName,
        bio: String = bioStatus,
        pres: String = presence,
        receipts: Boolean = readReceipts,
        bioPriv: String = bioPrivacy,
        presPriv: String = presencePrivacy,
        lastSeenPriv: String = lastSeenPrivacy,
        message: String = "Perubahan disimpan."
    ) {
        scope.launch {
            savingProfile = true
            api.updateProfile(
                displayName = name.trim(),
                bioStatus = bio.trim(),
                presence = pres,
                avatarUrl = avatarUrl,
                readReceiptsEnabled = receipts,
                bioPrivacy = bioPriv,
                presencePrivacy = presPriv,
                lastSeenPrivacy = lastSeenPriv
            ).onSuccess { updated ->
                savedName = name.trim()
                savedBio = bio.trim()
                onProfileUpdated(updated)
                statusMsg = message
            }.onFailure {
                statusMsg = "Gagal menyimpan: ${it.message}"
            }
            savingProfile = false
        }
    }

    fun openPrivacyDialog(field: String, currentValue: String, currentExceptions: Set<String>) {
        pendingPrivacyValue = currentValue
        pendingExceptions = currentExceptions
        privacyDialogField = field
    }

    // ---- Dialog penyunting foto (crop, zoom, putar) ----
    val bitmapToEdit = editorBitmap
    if (bitmapToEdit != null) {
        PhotoAdjustDialog(
            source = bitmapToEdit,
            onDismiss = { editorBitmap = null },
            onConfirm = { cropped ->
                editorBitmap = null
                uploadCropped(cropped)
            },
            onRemove = if (avatarUrl != null || avatarFile != null) {
                { editorBitmap = null; showRemoveConfirm = true }
            } else null
        )
    }

    // ---- Konfirmasi hapus foto ----
    if (showRemoveConfirm) {
        ConfirmDialog(
            title = "HAPUS FOTO PROFIL?",
            message = "Foto profil Anda akan dihapus dan diganti monogram inisial.",
            confirmLabel = "HAPUS",
            onDismiss = { showRemoveConfirm = false },
            onConfirm = {
                showRemoveConfirm = false
                removeAvatar()
            }
        )
    }

    // ---- Menu aksi foto (dipicu dari ikon kamera pada avatar) ----
    if (showPhotoMenu) {
        SyndicSheetDialog(title = "Foto Profil", onDismiss = { showPhotoMenu = false }) {
            PhotoMenuRow(
                label = "Ubah Foto",
                icon = Icons.Filled.PhotoCamera,
                enabled = !savingProfile,
                onClick = {
                    showPhotoMenu = false
                    photoPicker.launch("image/*")
                }
            )
            if (avatarUrl != null || avatarFile != null) {
                Spacer(modifier = Modifier.height(6.dp))
                PhotoMenuRow(
                    label = "Hapus Foto",
                    icon = Icons.Filled.Delete,
                    danger = true,
                    enabled = !removingPhoto,
                    onClick = {
                        showPhotoMenu = false
                        showRemoveConfirm = true
                    }
                )
            }
        }
    }

    // ---- Dialog Presensi (radio tunggal) ----
    if (showPresenceDialog) {
        SyndicSheetDialog(title = "Status Presensi", onDismiss = { showPresenceDialog = false }) {
            presences.forEach { (code, label) ->
                RadioOptionRow(
                    label = label,
                    selected = pendingPresence.equals(code, ignoreCase = true),
                    onClick = { pendingPresence = code }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            SheetActions(
                onCancel = { showPresenceDialog = false },
                onConfirm = {
                    val chosen = pendingPresence
                    presence = chosen
                    showPresenceDialog = false
                    saveProfile(pres = chosen, message = "Status presensi disimpan.")
                }
            )
        }
    }

    // ---- Dialog Privasi (radio + pengecualian kontak) ----
    val privacyField = privacyDialogField
    if (privacyField != null) {
        SyndicSheetDialog(
            title = "Privasi: ${privacyFieldLabel(privacyField)}",
            onDismiss = { privacyDialogField = null }
        ) {
            PRIVACY_OPTIONS.forEach { (code, label) ->
                RadioOptionRow(
                    label = label,
                    selected = pendingPrivacyValue == code,
                    onClick = { pendingPrivacyValue = code }
                )
            }

            if (pendingPrivacyValue == "contacts_except") {
                Spacer(modifier = Modifier.height(14.dp))
                SyndicDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "PENGECUALIAN KONTAK",
                    color = SyndicColors.InkMuted,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 1.4.sp
                )
                Spacer(modifier = Modifier.height(6.dp))

                if (acceptedContacts.isEmpty()) {
                    Text(
                        text = "Belum ada kontak terhubung.",
                        color = SyndicColors.InkMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        acceptedContacts.forEach { contact ->
                            val checked = contact.id in pendingExceptions
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SyndicShapes.Small)
                                    .clickable {
                                        pendingExceptions =
                                            if (checked) pendingExceptions - contact.id else pendingExceptions + contact.id
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(SyndicShapes.Small)
                                        .background(if (checked) SyndicColors.PureBlack else SyndicColors.PureWhite)
                                        .border(1.dp, SyndicColors.Border, SyndicShapes.Small),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) {
                                        Text(text = "X", color = SyndicColors.PureWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(text = contact.displayName, color = SyndicColors.PureBlack, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(text = "PIN: ${contact.pin}", color = SyndicColors.InkMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            SheetActions(
                onCancel = { privacyDialogField = null },
                onConfirm = {
                    val field = privacyField
                    val value = pendingPrivacyValue
                    val exSet = pendingExceptions
                    when (field) {
                        "bio" -> bioPrivacy = value
                        "presence" -> presencePrivacy = value
                        "last_seen" -> lastSeenPrivacy = value
                    }
                    val now = exceptions.toMutableMap()
                    now[field] = exSet
                    exceptions = now
                    privacyDialogField = null

                    if (value == "contacts_except") {
                        scope.launch {
                            api.updatePrivacyExceptions(field, exSet.toList())
                                .onFailure { statusMsg = "Gagal simpan pengecualian: ${it.message}" }
                        }
                    }
                    saveProfile(message = "Privasi ${privacyFieldLabel(field)} disimpan.")
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.PureWhite)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // ---------- Kartu identitas ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .syndicSurface(SyndicShapes.Card, SyndicColors.PureWhite, 4.dp, SyndicColors.Border)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(SyndicColors.SurfaceElevated)
                        .border(1.dp, SyndicColors.Border, CircleShape)
                        .clickable(enabled = !savingProfile && !removingPhoto) { showPhotoMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarImage != null) {
                        Image(
                            bitmap = avatarImage,
                            contentDescription = "Foto profil",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        SyndicMonogram(name = displayName, presence = presence, size = 84.dp)
                    }
                    if (savingProfile || removingPhoto) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SyndicColors.PureWhite.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = SyndicColors.PureBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(SyndicColors.PureBlack)
                        .border(2.dp, SyndicColors.PureWhite, CircleShape)
                        .clickable(enabled = !savingProfile && !removingPhoto) { showPhotoMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = "Opsi foto profil",
                        tint = SyndicColors.PureWhite,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName.ifBlank { "Tanpa nama" },
                    color = SyndicColors.PureBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .background(SyndicColors.SurfaceElevated, SyndicShapes.Pill)
                            .border(1.dp, SyndicColors.Border, SyndicShapes.Pill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "PIN: ${currentUser.pin}",
                            color = SyndicColors.InkMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 0.5.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    SyndicPresenceBadge(presence = presence)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = currentUser.email,
                    color = SyndicColors.InkSubtle,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }

        // ---------- Aksi foto dipindah ke menu ikon kamera pada avatar ----------

        if (statusMsg != null) {
            Text(
                text = statusMsg!!,
                color = SyndicColors.PureBlack,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(SyndicShapes.Field)
                    .background(SyndicColors.SurfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        // ---------- Identitas ----------
        SyndicSectionHeader(title = "Identitas", trailing = if (savingProfile) "MENYIMPAN…" else null)
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            SyndicTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = "Nama Tampilan",
                placeholder = "Nama Anda",
                modifier = Modifier.onFocusChanged { st ->
                    if (nameFocused && !st.isFocused && displayName.trim() != savedName) {
                        saveProfile(message = "Nama diperbarui.")
                    }
                    nameFocused = st.isFocused
                }
            )
            Spacer(modifier = Modifier.height(14.dp))
            SyndicTextField(
                value = bioStatus,
                onValueChange = { bioStatus = it },
                label = "Status Bio",
                placeholder = "Tersedia / Sibuk...",
                modifier = Modifier.onFocusChanged { st ->
                    if (bioFocused && !st.isFocused && bioStatus.trim() != savedBio) {
                        saveProfile(message = "Status bio diperbarui.")
                    }
                    bioFocused = st.isFocused
                }
            )
        }

        // ---------- Presensi ----------
        SyndicSectionHeader(title = "Status Presensi")
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            SettingRow(
                label = "Status",
                value = presenceLabel(presence),
                onClick = {
                    pendingPresence = presence
                    showPresenceDialog = true
                }
            )
        }

        // ---------- Privasi ----------
        SyndicSectionHeader(title = "Privasi")
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            SettingRowSwitch(
                label = "Laporan Dibaca",
                checked = readReceipts,
                onCheckedChange = {
                    readReceipts = it
                    saveProfile(
                        receipts = it,
                        message = if (it) "Laporan dibaca diaktifkan." else "Laporan dibaca dimatikan."
                    )
                }
            )
            Spacer(modifier = Modifier.height(12.dp))
            SettingRow(
                label = "Siapa yang bisa lihat bio",
                value = privacyValueLabel(bioPrivacy, exceptions["bio"]?.size ?: 0),
                onClick = { openPrivacyDialog("bio", bioPrivacy, exceptions["bio"] ?: emptySet()) }
            )
            Spacer(modifier = Modifier.height(12.dp))
            SettingRow(
                label = "Siapa yang bisa lihat online/offline",
                value = privacyValueLabel(presencePrivacy, exceptions["presence"]?.size ?: 0),
                onClick = { openPrivacyDialog("presence", presencePrivacy, exceptions["presence"] ?: emptySet()) }
            )
            Spacer(modifier = Modifier.height(12.dp))
            SettingRow(
                label = "Siapa yang bisa lihat terakhir dilihat",
                value = privacyValueLabel(lastSeenPrivacy, exceptions["last_seen"]?.size ?: 0),
                onClick = { openPrivacyDialog("last_seen", lastSeenPrivacy, exceptions["last_seen"] ?: emptySet()) }
            )
        }

        // ---------- Akun ----------
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (BuildConfig.DEBUG) {
                Spacer(modifier = Modifier.height(20.dp))
                SyndicDivider()
                Spacer(modifier = Modifier.height(14.dp))
                SyndicTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = "Backend URL",
                    monospace = true
                )
                Spacer(modifier = Modifier.height(10.dp))
                SyndicOutlinedButton(
                    text = "Simpan URL",
                    onClick = {
                        api.baseUrl = serverUrl
                        statusMsg = "URL disimpan: ${api.baseUrl}"
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            SyndicOutlinedButton(
                text = "Keluar Sesi (Logout)",
                onClick = onLogout,
                borderColor = Color(0xFFDC2626),
                leadingIcon = Icons.AutoMirrored.Filled.Logout,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

/**
 * Dialog penyuntingan foto profil: crop persegi dengan gesture geser + cubit,
 * tombol putar 90°, dan opsi hapus foto.
 */
@Composable
private fun PhotoAdjustDialog(
    source: Bitmap,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit,
    onRemove: (() -> Unit)?
) {
    val frameDp = 264.dp

    var zoom by remember { mutableFloatStateOf(1f) }
    var rotSteps by remember { mutableIntStateOf(0) }
    var tx by remember { mutableFloatStateOf(0f) }
    var ty by remember { mutableFloatStateOf(0f) }

    val srcW = source.width.toFloat()
    val srcH = source.height.toFloat()
    // Skala awal agar gambar menutupi frame persegi (cover).
    val cover = maxOf(AVATAR_OUT_PX / srcW, AVATAR_OUT_PX / srcH)

    val paint = remember {
        Paint().apply {
            isFilterBitmap = true
            isAntiAlias = true
        }
    }

    fun clampOffsets() {
        val rotated = rotSteps % 2 != 0
        val scaledW = (if (rotated) srcH else srcW) * cover * zoom
        val scaledH = (if (rotated) srcW else srcH) * cover * zoom
        val maxTx = maxOf(0f, (scaledW - AVATAR_OUT_PX) / 2f)
        val maxTy = maxOf(0f, (scaledH - AVATAR_OUT_PX) / 2f)
        tx = tx.coerceIn(-maxTx, maxTx)
        ty = ty.coerceIn(-maxTy, maxTy)
    }

    LaunchedEffect(zoom, rotSteps) { clampOffsets() }

    fun buildMatrix(space: Float): android.graphics.Matrix {
        val r = space / AVATAR_OUT_PX
        return android.graphics.Matrix().apply {
            postTranslate(-srcW / 2f, -srcH / 2f)
            postScale(cover * zoom, cover * zoom)
            postRotate(rotSteps * 90f)
            postTranslate(AVATAR_OUT_PX / 2f + tx, AVATAR_OUT_PX / 2f + ty)
            postScale(r, r)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .syndicSurface(SyndicShapes.Sheet, SyndicColors.PureWhite, 10.dp)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "SESUAIKAN FOTO PROFIL",
                color = SyndicColors.PureBlack,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 1.4.sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .size(frameDp)
                    .clip(CircleShape)
                    .background(SyndicColors.SurfaceElevated)
                    .border(1.dp, SyndicColors.Border, CircleShape)
                    .pointerInput(source) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val pxToOut = AVATAR_OUT_PX / size.width.toFloat()
                            zoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                            tx += pan.x * pxToOut
                            ty += pan.y * pxToOut
                            clampOffsets()
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawBitmap(source, buildMatrix(size.width), paint)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Cubit untuk zoom · geser untuk atur posisi",
                color = SyndicColors.InkSubtle,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SyndicOutlinedButton(
                    text = "Putar 90°",
                    onClick = {
                        rotSteps = (rotSteps + 1) % 4
                        clampOffsets()
                    },
                    modifier = Modifier.weight(1f)
                )
                SyndicOutlinedButton(
                    text = "Reset",
                    onClick = {
                        zoom = 1f
                        rotSteps = 0
                        tx = 0f
                        ty = 0f
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "ZOOM",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Slider(
                    value = zoom,
                    onValueChange = { zoom = it.coerceIn(1f, 4f) },
                    valueRange = 1f..4f,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SyndicOutlinedButton(
                    text = "Batal",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                SyndicButton(
                    text = "Simpan",
                    onClick = {
                        val cropped = cropToSquare(source, buildMatrix(AVATAR_OUT_PX))
                        onConfirm(cropped)
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            if (onRemove != null) {
                Spacer(modifier = Modifier.height(10.dp))
                SyndicOutlinedButton(
                    text = "Hapus Foto Profil",
                    onClick = onRemove,
                    borderColor = Color(0xFFDC2626),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Render hasil akhir persegi dari transform yang sama dengan pratinjau (WYSIWYG). */
private fun cropToSquare(source: Bitmap, matrix: android.graphics.Matrix): Bitmap {
    val size = AVATAR_OUT_PX.toInt()
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = Paint().apply {
        isFilterBitmap = true
        isAntiAlias = true
    }
    canvas.drawBitmap(source, matrix, paint)
    return out
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .syndicSurface(SyndicShapes.Sheet, SyndicColors.PureWhite, 10.dp)
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = null,
                    tint = Color(0xFFDC2626),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    color = SyndicColors.PureBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    letterSpacing = 1.2.sp
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = message,
                color = SyndicColors.InkMuted,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SyndicOutlinedButton(
                    text = "Batal",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                SyndicButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Decode berkas gambar dengan downsampling agar hemat memori (dipakai di background). */
private fun decodeFileDownsampled(path: String, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

/** Decode Uri dari galeri dengan downsampling (dipakai di background). */
private fun decodeUriDownsampled(context: android.content.Context, uri: Uri, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}.getOrNull()

// Opsi visibilitas privacy: kode backend -> label tampilan.
private val PRIVACY_OPTIONS = listOf(
    "everyone" to "SEMUA",
    "contacts" to "KONTAK",
    "contacts_except" to "KECUALI",
    "nobody" to "TIDAK ADA"
)

private fun privacyFieldLabel(field: String): String = when (field) {
    "bio" -> "BIO"
    "presence" -> "ONLINE/OFFLINE"
    "last_seen" -> "TERAKHIR DILIHAT"
    else -> field.uppercase()
}

/** Label tampilan untuk kode presensi (tersedia/busy/away/brb). */
private fun presenceLabel(code: String): String = when (code.lowercase()) {
    "available" -> "TERSEDIA"
    "busy", "dnd" -> "BUSY (DND)"
    "away" -> "AWAY"
    "brb" -> "BE RIGHT BACK"
    "online" -> "ONLINE"
    else -> code.uppercase()
}

/** Nilai tampilan ringkas untuk setelan privasi + jumlah pengecualian bila ada. */
private fun privacyValueLabel(value: String, exceptionCount: Int = 0): String {
    val base = PRIVACY_OPTIONS.firstOrNull { it.first == value }?.second ?: value.uppercase()
    return if (value == "contacts_except" && exceptionCount > 0) "$base ($exceptionCount)" else base
}

/** Baris setelan: label + nilai aktif + chevron; ketuk untuk membuka modal pilihan. */
@Composable
private fun SettingRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SyndicShapes.Field)
            .background(SyndicColors.PureWhite)
            .border(1.dp, SyndicColors.Border, SyndicShapes.Field)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = SyndicColors.PureBlack,
            fontSize = 13.5.sp,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            color = SyndicColors.InkMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = SyndicColors.InkSubtle,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Baris setelan dengan sakelar (untuk opsi boolean seperti Laporan Dibaca). */
@Composable
private fun SettingRowSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SyndicShapes.Field)
            .background(SyndicColors.PureWhite)
            .border(1.dp, SyndicColors.Border, SyndicShapes.Field)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = SyndicColors.PureBlack,
            fontSize = 13.5.sp,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SyndicColors.PureWhite,
                checkedTrackColor = SyndicColors.PureBlack,
                checkedBorderColor = SyndicColors.PureBlack,
                uncheckedThumbColor = SyndicColors.PureWhite,
                uncheckedTrackColor = SyndicColors.SurfaceElevated,
                uncheckedBorderColor = SyndicColors.Border
            )
        )
    }
}

/** Kerangka modal putih dengan judul tebal di atas. */
@Composable
private fun SyndicSheetDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .syndicSurface(SyndicShapes.Sheet, SyndicColors.PureWhite, 10.dp)
                .padding(18.dp)
        ) {
            Text(
                text = title.uppercase(),
                color = SyndicColors.PureBlack,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                letterSpacing = 1.4.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

/** Baris aksi pada menu foto (ikon + label, opsi hapus berwarna merah). */
@Composable
private fun PhotoMenuRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> SyndicColors.InkSubtle
        danger -> Color(0xFFDC2626)
        else -> SyndicColors.PureBlack
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SyndicShapes.Field)
            .background(SyndicColors.SurfaceElevated)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Baris pilihan radio (lingkaran terisi bila dipilih). */
@Composable
private fun RadioOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SyndicShapes.Small)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) SyndicColors.PureBlack else SyndicColors.Border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(SyndicColors.PureBlack)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            color = SyndicColors.PureBlack,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

/** Baris tombol BATAL/SIMPAN yang dipakai seragam di dalam modal. */
@Composable
private fun SheetActions(onCancel: () -> Unit, onConfirm: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SyndicOutlinedButton(
            text = "BATAL",
            onClick = onCancel,
            modifier = Modifier.weight(1f)
        )
        SyndicButton(
            text = "SIMPAN",
            onClick = onConfirm,
            modifier = Modifier.weight(1f)
        )
    }
}
