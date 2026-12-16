package com.ggstream.ui.screen

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import coil.compose.AsyncImage
import com.ggstream.AccentRed
import com.ggstream.AccentText
import com.ggstream.Border
import com.ggstream.CardBg
import com.ggstream.ChatManager
import com.ggstream.FieldBg
import com.ggstream.LiveRed
import com.ggstream.LiveStats
import com.ggstream.SegSel
import com.ggstream.SegSelText
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PulsingDot() {
    // Pause the animation while the UI is in the background: the infinite
    // transition drives a recomposition every frame, and with the app on
    // the home screen nobody can see the dot. A static dot is drawn
    // instead, so the main thread is not kept busy by an invisible
    // animation.
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    if (!resumed) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(LiveRed, CircleShape)
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "live-dot")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot-alpha"
    )
    Box(
        modifier = Modifier
            .size(10.dp)
            .alpha(alpha)
            .background(LiveRed, CircleShape)
    )
}

@Composable
fun StatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
    }
}

// Live-stream counters, on their own flow. Collecting them here (instead
// of reading the main screen state) means the 2 s stats refresh recomposes
// only these rows, not the whole Live tab.
@Composable
fun LiveStatsSection(liveStatsFlow: StateFlow<LiveStats>) {
    val stats by liveStatsFlow.collectAsState()
    Column {
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            StatItem(
                label = "Status",
                value = stats.youtubeState,
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Sent",
                value = formatBytes(stats.youtubeBytes),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Audio frames",
                value = stats.audioFrames.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            StatItem(
                label = "Video frames",
                value = stats.youtubeVideoFrames.toString(),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Dropped",
                value = stats.youtubeDropped.toString(),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Reconnects",
                value = stats.youtubeReconnects.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            StatItem(
                label = "Bitrate",
                value = if (stats.youtubeBitrateKbps > 0)
                    "${stats.youtubeBitrateKbps} Kbps" else "-",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.weight(2f))
        }
        if (stats.youtubeLastError.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stats.youtubeLastError,
                fontSize = 12.sp,
                color = LiveRed
            )
        }
    }
}

@Composable
fun SourceOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    enabled: Boolean = true
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(
                if (selected) SegSel else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> TextSecondary.copy(alpha = 0.4f)
                selected -> SegSelText
                else -> TextSecondary
            },
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun StreamField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    var showSecret by remember { mutableStateOf(false) }
    Column {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = TextSecondary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = TextSecondary.copy(alpha = 0.6f)) },
            singleLine = true,
            visualTransformation = if (secret && !showSecret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            trailingIcon = if (secret) {
                {
                    TextButton(onClick = { showSecret = !showSecret }) {
                        Text(
                            text = if (showSecret) "Hide" else "Show",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                }
            } else null,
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
}

@Composable
fun YouTubeAccountCard(
    ytSignedIn: Boolean,
    ytChannel: ChatManager.ChannelInfo?,
    chatError: String?,
    onConnectYouTube: () -> Unit,
    onDisconnectYouTube: () -> Unit,
    onSwitchChannel: () -> Unit
) {
    Column {
        if (!ytSignedIn) {
            Button(
                onClick = onConnectYouTube,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Connect YouTube", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ytChannel != null) {
                    if (ytChannel.avatarUrl != null) {
                        AsyncImage(
                            model = ytChannel.avatarUrl,
                            contentDescription = "Channel avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .background(AccentRed, CircleShape)
                        ) {
                            Text(
                                text = ytChannel.title.firstOrNull()?.toString() ?: "?",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ytChannel?.title ?: "Connected",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ytChannel?.handle != null) {
                        Text(
                            text = ytChannel.handle,
                            fontSize = 13.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onSwitchChannel) {
                        Text(
                            text = "Switch channel",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                    TextButton(onClick = onDisconnectYouTube) {
                        Text(
                            text = "Disconnect",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                }
            }
        }
        if (chatError != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = chatError,
                fontSize = 13.sp,
                color = if (chatError.startsWith("Checking")) TextSecondary else LiveRed
            )
        }
    }
}

@Composable
fun LiveChatCard(
    overlayGranted: Boolean,
    chatEnabled: Boolean,
    onAllowOverlay: () -> Unit,
    onToggleChat: (Boolean) -> Unit
) {
    Column {
        if (!overlayGranted) {
            Text(
                text = "Live chat",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAllowOverlay,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FieldBg,
                    contentColor = TextPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Allow floating chat over other apps", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Android needs this permission for the chat window to appear over your game.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Live chat",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                SlidingOnOffToggle(
                    checked = chatEnabled,
                    onCheckedChange = onToggleChat
                )
            }
        }
    }
}

@Composable
fun SlidingOnOffToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(110.dp)
            .background(FieldBg, RoundedCornerShape(12.dp))
            .padding(4.dp)
            .clickable { onCheckedChange(!checked) }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
        ) {
            val half = maxWidth / 2
            val offset by animateDpAsState(
                targetValue = if (checked) 0.dp else half,
                animationSpec = tween(250),
                label = "toggleSlide"
            )
            Box(
                modifier = Modifier
                    .offset(x = offset)
                    .width(half)
                    .fillMaxHeight()
                    .background(AccentRed, RoundedCornerShape(9.dp))
            )
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "On",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (checked) Color.White else TextSecondary
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Off",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (checked) TextSecondary else Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun ConnectMethodRadio(selected: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .border(
                2.dp,
                if (selected) AccentRed else TextSecondary,
                CircleShape
            )
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(AccentRed, CircleShape)
            )
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

/// Friendly name for a recording save location. A plain path (the default
/// "Movies/LiveStream") is shown as-is; a picked folder (a Storage Access
/// Framework tree URI like content://.../tree/primary%3AMovies%2FGGStream)
/// shows its path, e.g. "Movies/GGStream".
fun saveLocationDisplayName(location: String): String {
    if (!location.startsWith("content://")) return location
    return try {
        val treeId = DocumentsContract.getTreeDocumentId(Uri.parse(location))
        val path = treeId.substringAfter(":", "")
        if (path.isEmpty()) location else path
    } catch (_: Exception) {
        location
    }
}
