package com.ggstream

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CreateLivestreamScreen(
    savedBroadcast: SavedBroadcast?,
    onBack: () -> Unit,
    onSaved: (SavedBroadcast) -> Unit,
    onBroadcastDeleted: (String) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Tabs: 0 = Scheduled list, 1 = form. The form is empty (create mode)
    // until Change is tapped on a stream, which loads that stream's
    // details into it and renames the tab to "Change details".
    var selectedTab by remember { mutableStateOf(0) }
    var editingBroadcast by remember { mutableStateOf<BroadcastItem?>(null) }
    // Keyed on the edited stream, so the form loads its details when
    // Change is tapped and resets to empty for a new livestream.
    var title by remember(editingBroadcast?.id) {
        mutableStateOf(editingBroadcast?.snippet?.title ?: "")
    }
    var description by remember(editingBroadcast?.id) {
        mutableStateOf(editingBroadcast?.snippet?.description ?: "")
    }
    var privacy by remember(editingBroadcast?.id) {
        mutableStateOf(
            editingBroadcast?.status?.privacyStatus ?: YouTubeLiveManager.PRIVACY_PUBLIC
        )
    }
    var thumbnailUri by remember(editingBroadcast?.id) { mutableStateOf<Uri?>(null) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val pickThumbnail = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        thumbnailUri = uri
        error = null
    }

    var broadcasts by remember { mutableStateOf<List<BroadcastItem>?>(null) }
    var loadingBroadcasts by remember { mutableStateOf(true) }
    var broadcastsError by remember { mutableStateOf<String?>(null) }
    var selectingId by remember { mutableStateOf<String?>(null) }
    var broadcastToDelete by remember { mutableStateOf<BroadcastItem?>(null) }
    var deletingId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val result = YouTubeLiveManager.listScheduledBroadcasts(context)
        loadingBroadcasts = false
        result.onSuccess { broadcasts = it }
        result.onFailure { broadcastsError = it.message ?: "Could not load your livestreams." }
    }

    // Reads the picked thumbnail (if any) on IO. Returns null on failure
    // (error is already set); (null, null) means no thumbnail was picked.
    suspend fun loadThumbnail(): Pair<ByteArray?, String?>? {
        if (thumbnailUri == null) return null to null
        val (bytes, mime) = withContext(Dispatchers.IO) {
            readThumbnailBytes(context, thumbnailUri!!)
        }
        if (bytes == null) {
            error = "Could not read the thumbnail image."
            return null
        }
        if (bytes.size > 50 * 1024 * 1024) {
            error = "Thumbnail must be under 50 MB."
            return null
        }
        return bytes to mime
    }

    // Tapping the form tab always opens a fresh create form — no stream
    // is loaded into it until Change is tapped on a stream.
    fun selectTab(tab: Int) {
        if (tab == 1 && selectedTab != 1) {
            editingBroadcast = null
        }
        selectedTab = tab
    }

    // Bottom button of the form tab. Create mode (editingBroadcast == null)
    // creates a new livestream and makes it the current one. Change mode
    // updates the edited stream: if it is the current one the screen
    // closes with it saved; any other stream just updates in the list.
    fun submit() {
        if (creating) return
        creating = true
        error = null
        scope.launch {
            val thumb = loadThumbnail()
            if (thumb == null) {
                creating = false
                return@launch
            }
            val (thumbBytes, thumbMime) = thumb
            val editing = editingBroadcast
            val result = if (editing != null && editing.id != null) {
                val base = if (editing.id == savedBroadcast?.id) {
                    savedBroadcast!!
                } else {
                    SavedBroadcast(
                        id = editing.id,
                        title = editing.snippet?.title?.ifBlank { null }
                            ?: YouTubeLiveManager.DEFAULT_TITLE,
                        description = editing.snippet?.description ?: "",
                        privacyStatus = editing.status?.privacyStatus
                            ?: YouTubeLiveManager.PRIVACY_PUBLIC,
                        rtmpUrl = "",
                        streamKey = "",
                        liveChatId = editing.snippet?.liveChatId
                    )
                }
                YouTubeLiveManager.updateLivestream(
                    context = context,
                    broadcast = base,
                    title = title,
                    description = description,
                    privacyStatus = privacy,
                    thumbnailBytes = thumbBytes,
                    thumbnailMime = thumbMime
                )
            } else {
                YouTubeLiveManager.createLivestream(
                    context = context,
                    title = title,
                    description = description,
                    privacyStatus = privacy,
                    thumbnailBytes = thumbBytes,
                    thumbnailMime = thumbMime
                )
            }
            creating = false
            result.onSuccess { updated ->
                if (editing != null) {
                    if (editing.id == savedBroadcast?.id) {
                        onSaved(updated)
                    } else {
                        broadcasts = broadcasts?.map { item ->
                            if (item.id == updated.id) {
                                item.copy(
                                    snippet = item.snippet?.copy(
                                        title = updated.title,
                                        description = updated.description
                                    ),
                                    status = item.status?.copy(
                                        privacyStatus = updated.privacyStatus
                                    )
                                )
                            } else {
                                item
                            }
                        }
                        editingBroadcast = null
                        selectedTab = 0
                    }
                } else {
                    onSaved(updated)
                }
            }
            result.onFailure {
                error = it.message ?: if (editing != null) {
                    "Could not update the livestream."
                } else {
                    "Could not create the livestream."
                }
            }
        }
    }

    Surface(
        color = Bg,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    Text(
                        text = "‹ Back",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentRed
                    )
                }
                Text(
                    text = "Livestream",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardBg, RoundedCornerShape(14.dp))
                    .padding(4.dp)
            ) {
                SourceOption(
                    label = "Scheduled",
                    selected = selectedTab == 0,
                    onClick = { selectTab(0) },
                    modifier = Modifier.weight(1f)
                )
                SourceOption(
                    label = if (editingBroadcast == null) "Create new" else "Change details",
                    selected = selectedTab == 1,
                    onClick = { selectTab(1) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (error != null) {
                Text(
                    text = error!!,
                    fontSize = 13.sp,
                    color = LiveRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LiveRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }

            if (selectedTab == 0) {
            Surface(
                color = CardBg,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Scheduled Livestreams",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Pick one to go live on it.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    when {
                        loadingBroadcasts -> {
                            Text(
                                text = "Loading…",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }
                        broadcastsError != null -> {
                            Text(
                                text = broadcastsError!!,
                                fontSize = 13.sp,
                                color = LiveRed
                            )
                        }
                        broadcasts.isNullOrEmpty() -> {
                            Text(
                                text = "No scheduled or live livestreams on YouTube yet.",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }
                        else -> {
                            broadcasts!!.forEach { item ->
                                val isCurrent = savedBroadcast?.id == item.id
                                val isSelecting = selectingId == item.id
                                Surface(
                                    color = if (isCurrent) FieldBg else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp)
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = item.snippet?.title?.ifBlank { null }
                                                    ?: "Live stream",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary,
                                                maxLines = 1
                                            )
                                            val scheduled = item.snippet?.scheduledStartTime
                                            if (scheduled != null) {
                                                Text(
                                                    text = formatScheduledTime(scheduled),
                                                    fontSize = 12.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                            Text(
                                                text = listOfNotNull(
                                                    when (item.status?.lifeCycleStatus) {
                                                        "live", "liveStarting" -> "Live now"
                                                        "created" -> "Scheduled"
                                                        else -> item.status?.lifeCycleStatus
                                                    },
                                                    when (item.status?.privacyStatus) {
                                                        YouTubeLiveManager.PRIVACY_PUBLIC -> "Public"
                                                        YouTubeLiveManager.PRIVACY_UNLISTED -> "Unlisted"
                                                        YouTubeLiveManager.PRIVACY_PRIVATE -> "Private"
                                                        else -> null
                                                    }
                                                ).joinToString(" · "),
                                                fontSize = 12.sp,
                                                color = TextSecondary
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = if (isSelecting) {
                                                    "Loading…"
                                                } else if (isCurrent) {
                                                    "Current"
                                                } else {
                                                    "Use this"
                                                },
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isCurrent || isSelecting) {
                                                    TextSecondary
                                                } else {
                                                    AccentRed
                                                },
                                                modifier = Modifier
                                                    .clickable(
                                                        enabled = !isCurrent && !isSelecting,
                                                        role = Role.Button
                                                    ) {
                                                        selectingId = item.id
                                                        error = null
                                                        scope.launch {
                                                            val result =
                                                                YouTubeLiveManager.useExistingBroadcast(
                                                                    context, item
                                                                )
                                                            selectingId = null
                                                            result.onSuccess { onSaved(it) }
                                                            result.onFailure {
                                                                error = it.message
                                                                    ?: "Could not use this livestream."
                                                            }
                                                        }
                                                    }
                                                    .padding(vertical = 10.dp)
                                                    // Fixed width so Change and Delete start
                                                    // at the same x in every row: this text
                                                    // is "Use this", "Current" or "Loading…"
                                                    // and the widths differ. Sized with the
                                                    // Change width below so the gaps between
                                                    // the three texts stay even, and kept
                                                    // tight so the gaps don't get wide.
                                                    .width(64.dp)
                                            )
                                            Text(
                                                text = "Change",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary,
                                                modifier = Modifier
                                                    .clickable(
                                                        enabled = item.id != null,
                                                        role = Role.Button
                                                    ) {
                                                        editingBroadcast = item
                                                        selectedTab = 1
                                                        error = null
                                                    }
                                                    .padding(vertical = 10.dp)
                                                    // Fixed width, matched to the first
                                                    // action, so Delete starts at the same
                                                    // x in every row and the gaps between
                                                    // the three texts stay even and tight.
                                                    .width(54.dp)
                                            )
                                            if (item.id != null) {
                                                Text(
                                                    text = if (deletingId == item.id) {
                                                        "Deleting…"
                                                    } else {
                                                        "Delete"
                                                    },
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (deletingId == item.id) {
                                                        TextSecondary
                                                    } else {
                                                        LiveRed
                                                    },
                                                    modifier = Modifier
                                                        .clickable(
                                                            enabled = deletingId != item.id,
                                                            role = Role.Button
                                                        ) { broadcastToDelete = item }
                                                        .padding(vertical = 10.dp)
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
            } else {
            Column {
                Text(
                    text = "Title",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    placeholder = { Text("Live stream", color = TextSecondary.copy(alpha = 0.6f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = FieldBg,
                        unfocusedContainerColor = FieldBg,
                        focusedBorderColor = Color(0x33FFFFFF),
                        unfocusedBorderColor = Border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentRed
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column {
                Text(
                    text = "Description",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(5000) },
                    placeholder = { Text("Say something about the stream", color = TextSecondary.copy(alpha = 0.6f)) },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = FieldBg,
                        unfocusedContainerColor = FieldBg,
                        focusedBorderColor = Color(0x33FFFFFF),
                        unfocusedBorderColor = Border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentRed
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column {
                Text(
                    text = "Privacy",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CardBg, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    SourceOption(
                        label = "Public",
                        selected = privacy == YouTubeLiveManager.PRIVACY_PUBLIC,
                        onClick = { privacy = YouTubeLiveManager.PRIVACY_PUBLIC },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Unlisted",
                        selected = privacy == YouTubeLiveManager.PRIVACY_UNLISTED,
                        onClick = { privacy = YouTubeLiveManager.PRIVACY_UNLISTED },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Private",
                        selected = privacy == YouTubeLiveManager.PRIVACY_PRIVATE,
                        onClick = { privacy = YouTubeLiveManager.PRIVACY_PRIVATE },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Column {
                Text(
                    text = "Thumbnail (optional)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                // In change mode the stream's current thumbnail is shown
                // until a new one is picked.
                val currentThumbUrl = if (thumbnailUri == null) {
                    editingBroadcast?.snippet?.thumbnails?.let {
                        it.medium?.url ?: it.high?.url ?: it.default?.url
                    }
                } else {
                    null
                }
                if (thumbnailUri != null) {
                    AsyncImage(
                        model = thumbnailUri,
                        contentDescription = "Thumbnail preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                } else if (currentThumbUrl != null) {
                    AsyncImage(
                        model = currentThumbUrl,
                        contentDescription = "Current thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = { pickThumbnail.launch("image/*") },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FieldBg,
                        contentColor = TextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (thumbnailUri == null && currentThumbUrl == null) {
                            "Pick a thumbnail"
                        } else {
                            "Change thumbnail"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                // Clears the picked thumbnail. In change mode the stream's
                // current thumbnail shows again; in create mode nothing is
                // uploaded and YouTube picks a frame. (YouTube's API has no
                // way to delete a thumbnail already on YouTube — that can
                // only be done in YouTube Studio.)
                if (thumbnailUri != null) {
                    TextButton(
                        onClick = { thumbnailUri = null },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Remove thumbnail",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                    }
                }
                Text(
                    text = if (currentThumbUrl != null) {
                        "JPG or PNG, under 50 MB. Leave it to keep the current thumbnail."
                    } else {
                        "JPG or PNG, under 50 MB. If you skip it, YouTube picks a frame from the stream."
                    },
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }

            Button(
                onClick = { submit() },
                enabled = !creating,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentRed,
                    contentColor = Color.White,
                    disabledContainerColor = AccentRedDark.copy(alpha = 0.4f),
                    disabledContentColor = Color.White.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(
                    text = when {
                        creating -> if (editingBroadcast == null) "Creating…" else "Updating…"
                        editingBroadcast == null -> "Create"
                        else -> "Save changes"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            }
        }
    }

    val itemToDelete = broadcastToDelete
    if (itemToDelete != null) {
        AlertDialog(
            onDismissRequest = { if (deletingId == null) broadcastToDelete = null },
            title = { Text("Delete this livestream?") },
            text = {
                Text(
                    "This removes \"" +
                        (itemToDelete.snippet?.title?.ifBlank { null } ?: "Live stream") +
                        "\" from YouTube. This can't be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = itemToDelete.id ?: run {
                            broadcastToDelete = null
                            return@TextButton
                        }
                        broadcastToDelete = null
                        deletingId = id
                        error = null
                        scope.launch {
                            val result = YouTubeLiveManager.deleteLivestream(context, itemToDelete)
                            deletingId = null
                            result.onSuccess {
                                broadcasts = broadcasts?.filterNot { it.id == id }
                                if (editingBroadcast?.id == id) editingBroadcast = null
                                onBroadcastDeleted(id)
                            }
                            result.onFailure {
                                error = it.message ?: "Could not delete this livestream."
                            }
                        }
                    }
                ) {
                    Text(
                        text = "Delete",
                        fontWeight = FontWeight.SemiBold,
                        color = LiveRed
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { broadcastToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun readThumbnailBytes(context: Context, uri: Uri): Pair<ByteArray?, String?> {
    return try {
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        bytes to mime
    } catch (_: Exception) {
        null to null
    }
}

private fun formatScheduledTime(iso: String): String {
    return try {
        val instant = java.time.Instant.parse(iso)
        val local = instant.atZone(java.time.ZoneId.systemDefault())
        local.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a"))
    } catch (_: Exception) {
        iso
    }
}
