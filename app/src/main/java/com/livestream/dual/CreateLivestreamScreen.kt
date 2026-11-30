package com.livestream.dual

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Keyed on the saved broadcast id, so the form resets when the current
    // livestream is deleted and a fresh one is being created.
    var title by remember(savedBroadcast?.id) { mutableStateOf(savedBroadcast?.title ?: "") }
    var description by remember(savedBroadcast?.id) {
        mutableStateOf(savedBroadcast?.description ?: "")
    }
    var privacy by remember(savedBroadcast?.id) {
        mutableStateOf(savedBroadcast?.privacyStatus ?: YouTubeLiveManager.PRIVACY_PUBLIC)
    }
    var thumbnailUri by remember(savedBroadcast?.id) { mutableStateOf<Uri?>(null) }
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

    // Primary button: updates the saved livestream, or creates one when
    // there is none. The secondary button always creates a new one.
    fun submit(createNew: Boolean) {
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
            val result = if (!createNew && savedBroadcast != null) {
                YouTubeLiveManager.updateLivestream(
                    context = context,
                    broadcast = savedBroadcast,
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
            result.onSuccess { onSaved(it) }
            result.onFailure {
                error = it.message ?: if (!createNew && savedBroadcast != null) {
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) {
                    Text(
                        text = "‹ Back",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentRed
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (savedBroadcast == null) "Create livestream" else "Livestream",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Spacer(Modifier.width(64.dp))
            }

            Surface(
                color = CardBg,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Scheduled Livestreams",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        // Same segmented look as the YouTube/RTMP toggle:
                        // CardBg container with a red selected option.
                        Box(
                            modifier = Modifier
                                .background(CardBg, RoundedCornerShape(14.dp))
                                .padding(4.dp)
                        ) {
                            SourceOption(
                                label = if (creating) "Creating…" else "Create new",
                                selected = true,
                                onClick = { submit(createNew = true) }
                            )
                        }
                    }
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
                                color = AccentRed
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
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
                                        Spacer(Modifier.width(8.dp))
                                        when {
                                            isCurrent -> Text(
                                                text = "Current",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AccentRed
                                            )
                                            isSelecting -> Text(
                                                text = "Loading…",
                                                fontSize = 13.sp,
                                                color = TextSecondary
                                            )
                                            else -> TextButton(
                                                onClick = {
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
                                            ) {
                                                Text(
                                                    text = "Use this",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = AccentRed
                                                )
                                            }
                                        }
                                        if (item.id != null) {
                                            if (deletingId == item.id) {
                                                Text(
                                                    text = "Deleting…",
                                                    fontSize = 13.sp,
                                                    color = TextSecondary
                                                )
                                            } else {
                                                TextButton(
                                                    onClick = { broadcastToDelete = item }
                                                ) {
                                                    Text(
                                                        text = "Delete",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = TextSecondary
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
            }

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
                        text = if (thumbnailUri == null) "Pick a thumbnail" else "Change thumbnail",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "JPG or PNG, under 50 MB. If you skip it, YouTube picks a frame from the stream.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }

            if (error != null) {
                Text(
                    text = error!!,
                    fontSize = 13.sp,
                    color = AccentRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AccentRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }

            Button(
                onClick = { submit(createNew = false) },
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
                        creating -> if (savedBroadcast == null) "Creating…" else "Updating…"
                        savedBroadcast == null -> "Create livestream"
                        else -> "Save changes"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = if (savedBroadcast == null) {
                    "Creating a livestream uses your YouTube connection — no stream key to copy. " +
                        "Going live later uses this livestream automatically."
                } else {
                    "Saving updates this livestream on YouTube — same livestream, same stream key, no new one is created."
                },
                fontSize = 12.sp,
                color = TextSecondary.copy(alpha = 0.7f)
            )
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
                        color = AccentRed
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
