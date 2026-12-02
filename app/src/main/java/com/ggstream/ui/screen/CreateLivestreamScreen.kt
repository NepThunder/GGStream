package com.ggstream.ui.screen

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ggstream.AccentRed
import com.ggstream.AccentRedDark
import com.ggstream.Bg
import com.ggstream.Border
import com.ggstream.CardBg
import com.ggstream.FieldBg
import com.ggstream.LiveRed
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.YouTubeLiveManager
import com.ggstream.ui.viewmodel.LivestreamSetupViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun CreateLivestreamScreen(
    mainViewModel: MainViewModel,
    viewModel: LivestreamSetupViewModel
) {
    BackHandler { mainViewModel.setShowLivestreamSetup(false) }
    val ui by viewModel.uiState.collectAsState()
    val mainUi by mainViewModel.uiState.collectAsState()
    val savedBroadcast = mainUi.savedBroadcast

    val pickThumbnail = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        viewModel.setThumbnailUri(uri)
    }

    LaunchedEffect(Unit) {
        viewModel.loadBroadcasts()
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
                    onClick = { mainViewModel.setShowLivestreamSetup(false) },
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
                    selected = ui.selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    modifier = Modifier.weight(1f)
                )
                SourceOption(
                    label = if (ui.editingBroadcast == null) "Create new" else "Change details",
                    selected = ui.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (ui.error != null) {
                Text(
                    text = ui.error!!,
                    fontSize = 13.sp,
                    color = LiveRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LiveRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }

            if (ui.selectedTab == 0) {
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
                        ui.loadingBroadcasts -> {
                            Text(
                                text = "Loading…",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }
                        ui.broadcastsError != null -> {
                            Text(
                                text = ui.broadcastsError!!,
                                fontSize = 13.sp,
                                color = LiveRed
                            )
                        }
                        ui.broadcasts.isNullOrEmpty() -> {
                            Text(
                                text = "No scheduled or live livestreams on YouTube yet.",
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                        }
                        else -> {
                            ui.broadcasts!!.forEach { item ->
                                val isCurrent = savedBroadcast?.id == item.id
                                val isSelecting = ui.selectingId == item.id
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
                                                    "Loading"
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
                                                        viewModel.useBroadcast(item)
                                                    }
                                                    .padding(vertical = 10.dp)
                                                    // Fixed width so Change and Delete start
                                                    // at the same x in every row: this text
                                                    // is "Use this", "Current" or "Loading…"
                                                    // and the widths differ. Sized with the
                                                    // Change width below so the gaps between
                                                    // the three texts stay even, and kept
                                                    // tight so the gaps don't get wide.
                                                    .width(50.dp)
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
                                                        viewModel.selectForChange(item)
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
                                                    text = if (ui.deletingId == item.id) {
                                                        "Deleting"
                                                    } else {
                                                        "Delete"
                                                    },
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (ui.deletingId == item.id) {
                                                        TextSecondary
                                                    } else {
                                                        LiveRed
                                                    },
                                                    modifier = Modifier
                                                        .clickable(
                                                            enabled = ui.deletingId != item.id,
                                                            role = Role.Button
                                                        ) { viewModel.requestDelete(item) }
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
                    value = ui.title,
                    onValueChange = { viewModel.setTitle(it) },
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
                    value = ui.description,
                    onValueChange = { viewModel.setDescription(it) },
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
                        selected = ui.privacy == YouTubeLiveManager.PRIVACY_PUBLIC,
                        onClick = { viewModel.setPrivacy(YouTubeLiveManager.PRIVACY_PUBLIC) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Unlisted",
                        selected = ui.privacy == YouTubeLiveManager.PRIVACY_UNLISTED,
                        onClick = { viewModel.setPrivacy(YouTubeLiveManager.PRIVACY_UNLISTED) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Private",
                        selected = ui.privacy == YouTubeLiveManager.PRIVACY_PRIVATE,
                        onClick = { viewModel.setPrivacy(YouTubeLiveManager.PRIVACY_PRIVATE) },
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
                val currentThumbUrl = if (ui.thumbnailUri == null) {
                    ui.editingBroadcast?.snippet?.thumbnails?.let {
                        it.medium?.url ?: it.high?.url ?: it.default?.url
                    }
                } else {
                    null
                }
                if (ui.thumbnailUri != null) {
                    AsyncImage(
                        model = ui.thumbnailUri,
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
                        text = if (ui.thumbnailUri == null && currentThumbUrl == null) {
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
                if (ui.thumbnailUri != null) {
                    TextButton(
                        onClick = { viewModel.setThumbnailUri(null) },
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
                onClick = { viewModel.submit() },
                enabled = !ui.creating,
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
                        ui.creating -> if (ui.editingBroadcast == null) "Creating…" else "Updating…"
                        ui.editingBroadcast == null -> "Create"
                        else -> "Save changes"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            }
        }
    }

    val itemToDelete = ui.broadcastToDelete
    if (itemToDelete != null) {
        AlertDialog(
            onDismissRequest = { if (ui.deletingId == null) viewModel.cancelDelete() },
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
                    onClick = { viewModel.confirmDelete() }
                ) {
                    Text(
                        text = "Delete",
                        fontWeight = FontWeight.SemiBold,
                        color = LiveRed
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelDelete() }) {
                    Text("Cancel")
                }
            }
        )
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
