package com.ggstream.ui.screen

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.AccentRedDark
import com.ggstream.AccentText
import com.ggstream.Border
import com.ggstream.CardBg
import com.ggstream.LiveRed
import com.ggstream.SegBg
import com.ggstream.StreamService
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.YouTubeLiveManager
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun LiveStreamScreen(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val liveUi by liveViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    // Persist the live quality and bitrate as they change, so a custom
    // bitrate survives leaving this screen (the setup screen replaces
    // it, which drops its remembered state) and the next launch.
    LaunchedEffect(liveUi.quality, liveUi.bitrateKbps) {
        liveViewModel.persistQualityAndBitrate(liveUi.quality, liveUi.bitrateKbps)
    }
    val live = serviceState.isStreaming
    val recording = serviceState.isRecording
    val liveSource = serviceState.source
    val qualityLabel = if (serviceState.quality == StreamService.QUALITY_1080P30) "1920×1080 @ 30fps" else "1280×720 @ 60fps"

    val context = LocalContext.current
    val pickSaveFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            liveViewModel.setRecSaveLocation(uri.toString())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .background(AccentRed, RoundedCornerShape(10.dp))
                    .clickable { mainViewModel.cycleTheme() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "GGStream",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
            Spacer(Modifier.weight(1f))
            if (live) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "LIVE",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else if (recording) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "REC",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else {
                Text(
                    text = "YouTube",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    modifier = Modifier
                        .background(CardBg, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SegBg, RoundedCornerShape(14.dp))
                .padding(4.dp)
        ) {
            SourceOption(
                label = "Live stream",
                selected = liveUi.mainTab == "live",
                onClick = { liveViewModel.setMainTab("live") },
                modifier = Modifier.weight(1f),
                enabled = !recording
            )
            SourceOption(
                label = "Recording",
                selected = liveUi.mainTab == "record",
                onClick = { liveViewModel.setMainTab("record") },
                modifier = Modifier.weight(1f),
                enabled = !live
            )
        }

        if (liveUi.mainTab == "live") {
        Surface(
            color = CardBg,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (live) "You're live" else if (recording) "Recording" else "Ready to go live",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (live) {
                        if (liveSource == StreamService.SOURCE_SCREEN) {
                            "Streaming your screen to YouTube · $qualityLabel"
                        } else {
                            "Streaming to YouTube · $qualityLabel"
                        }
                    } else if (recording) {
                        "Saving to Movies/LiveStream · $qualityLabel" +
                            (serviceState.recordingFileName?.let { " · $it" } ?: "")
                    } else if (liveUi.source == StreamService.SOURCE_SCREEN) {
                        "Your screen will be captured — start your game after going live."
                    } else {
                        "Camera + mic will stream to your YouTube channel."
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                if (live) {
                    LiveStatsSection(liveViewModel.liveStats)
                }
                if (recording) {
                    Spacer(Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        StatItem(
                            label = "Duration",
                            value = formatDuration(serviceState.recordingDurationMs),
                            modifier = Modifier.weight(1f)
                        )
                        StatItem(
                            label = "File size",
                            value = formatBytes(serviceState.recordingBytes),
                            modifier = Modifier.weight(1f)
                        )
                        StatItem(
                            label = "Source",
                            value = if (serviceState.source == StreamService.SOURCE_SCREEN) "Screen" else "Camera",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (!live && !recording) {
            Column {
                Text(
                    text = "Quality",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SegBg, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    SourceOption(
                        label = "720p60",
                        selected = liveUi.quality == StreamService.QUALITY_720P60,
                        onClick = { liveViewModel.setQuality(StreamService.QUALITY_720P60) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "1080p30",
                        selected = liveUi.quality == StreamService.QUALITY_1080P30,
                        onClick = { liveViewModel.setQuality(StreamService.QUALITY_1080P30) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!live && !recording) {
            Column {
                StreamField(
                    value = liveUi.bitrateText,
                    onValueChange = { liveViewModel.setBitrateText(it) },
                    label = "Bitrate (Kbps)",
                    placeholder = "8000",
                    keyboardType = KeyboardType.Number
                )
                if (liveUi.quality == StreamService.QUALITY_1080P30 && liveUi.enteredBitrateKbps in 1..5999) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "1080p needs at least 6 Mbps — YouTube recommends 14 Mbps.",
                        fontSize = 12.sp,
                        color = LiveRed
                    )
                } else if (liveUi.enteredBitrateKbps in 1..3999) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Below 4 Mbps, fast motion may look blocky.",
                        fontSize = 12.sp,
                        color = LiveRed
                    )
                }
            }
        }

        if (!live && !recording) {
            Column {
                Text(
                    text = "Source",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SegBg, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    SourceOption(
                        label = "Game (screen)",
                        selected = liveUi.source == StreamService.SOURCE_SCREEN,
                        onClick = { liveViewModel.setSource(StreamService.SOURCE_SCREEN) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Camera",
                        selected = liveUi.source == StreamService.SOURCE_CAMERA,
                        onClick = { liveViewModel.setSource(StreamService.SOURCE_CAMERA) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!live && !recording) {
            Column {
                Text(
                    text = "Sound",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SegBg, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    SourceOption(
                        label = "Internal + Mic",
                        selected = liveUi.effectiveAudioSource == StreamService.AUDIO_INTERNAL_MIC,
                        onClick = { liveViewModel.setAudioSource(StreamService.AUDIO_INTERNAL_MIC) },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        enabled = liveUi.source == StreamService.SOURCE_SCREEN
                    )
                    SourceOption(
                        label = "Internal only",
                        selected = liveUi.effectiveAudioSource == StreamService.AUDIO_INTERNAL,
                        onClick = { liveViewModel.setAudioSource(StreamService.AUDIO_INTERNAL) },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        enabled = liveUi.source == StreamService.SOURCE_SCREEN
                    )
                    SourceOption(
                        label = "Mic only",
                        selected = liveUi.effectiveAudioSource == StreamService.AUDIO_MIC,
                        onClick = { liveViewModel.setAudioSource(StreamService.AUDIO_MIC) },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp
                    )
                }
                if (liveUi.source == StreamService.SOURCE_CAMERA) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Internal audio needs screen capture.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
        }

        if (!live && mainUi.streamMode == StreamService.STREAM_MODE_YOUTUBE) {
            Column {
                Text(
                    text = "How to connect",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = CardBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.5.dp,
                        if (mainUi.connectMethod == StreamService.CONNECT_YOUTUBE) AccentRed else Border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { mainViewModel.setConnectMethod(StreamService.CONNECT_YOUTUBE) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Connect to YouTube",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Sign in once — the app creates the livestream and handles the stream key.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            ConnectMethodRadio(selected = mainUi.connectMethod == StreamService.CONNECT_YOUTUBE)
                        }
                        if (mainUi.connectMethod == StreamService.CONNECT_YOUTUBE) {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "Livestream",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            if (!mainUi.ytSignedIn) {
                                Text(
                                    text = "Connect YouTube below to create a livestream. Going live then needs no stream key.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            } else if (mainUi.savedBroadcast != null) {
                                Text(
                                    text = mainUi.savedBroadcast!!.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = when (mainUi.savedBroadcast!!.privacyStatus) {
                                        YouTubeLiveManager.PRIVACY_PUBLIC -> "Public"
                                        YouTubeLiveManager.PRIVACY_UNLISTED -> "Unlisted"
                                        else -> "Private"
                                    },
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { mainViewModel.setShowLivestreamSetup(true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FieldBg,
                                        contentColor = TextPrimary
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Show all", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Text(
                                    text = "No livestream selected. Select a scheduled stream or create a new one — Go live needs a livestream.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { mainViewModel.setShowLivestreamSetup(true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FieldBg,
                                        contentColor = TextPrimary
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Select or create a livestream", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            YouTubeAccountCard(
                                ytSignedIn = mainUi.ytSignedIn,
                                ytChannel = mainUi.ytChannel,
                                chatError = mainUi.chatError,
                                onConnectYouTube = { mainViewModel.launchWebAuth() },
                                onDisconnectYouTube = { mainViewModel.disconnectYouTube() },
                                onSwitchChannel = { mainViewModel.launchWebAuth() }
                            )
                            Spacer(Modifier.height(16.dp))
                            LiveChatCard(
                                overlayGranted = mainUi.overlayGranted,
                                chatEnabled = mainUi.chatEnabled,
                                onAllowOverlay = { mainViewModel.openOverlaySettings() },
                                onToggleChat = { mainViewModel.setChatEnabled(it) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = CardBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.5.dp,
                        if (mainUi.connectMethod == StreamService.CONNECT_RTMP) AccentRed else Border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { mainViewModel.setConnectMethod(StreamService.CONNECT_RTMP) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "RTMP",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Paste your own RTMP URL and stream key. No sign-in needed.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            ConnectMethodRadio(selected = mainUi.connectMethod == StreamService.CONNECT_RTMP)
                        }
                        if (mainUi.connectMethod == StreamService.CONNECT_RTMP) {
                            Spacer(Modifier.height(14.dp))
                            StreamField(
                                value = liveUi.youtubeUrl,
                                onValueChange = { liveViewModel.setYoutubeUrl(it) },
                                label = "YouTube RTMP URL",
                                placeholder = "rtmps://a.rtmps.youtube.com/live2"
                            )
                            StreamField(
                                value = liveUi.youtubeKey,
                                onValueChange = { liveViewModel.setYoutubeKey(it) },
                                label = "Stream key",
                                placeholder = "Your Stream Key",
                                secret = true
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Your key stays on this device.",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        if (live) {
            Button(
                onClick = { liveViewModel.stop() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CardBg,
                    contentColor = AccentRed
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Stop streaming", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else if (recording) {
            Button(
                onClick = { liveViewModel.stop() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CardBg,
                    contentColor = AccentRed
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Stop recording", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else if (!mainUi.permissionsGranted) {
            Button(
                onClick = { mainViewModel.requestPermissionsIfNeeded() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Allow camera & microphone", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = "Camera and microphone access is needed to stream.",
                fontSize = 13.sp,
                color = TextSecondary
            )
        } else if (mainUi.streamMode == StreamService.STREAM_MODE_YOUTUBE && mainUi.connectMethod == StreamService.CONNECT_YOUTUBE) {
            Button(
                onClick = { liveViewModel.goLiveYouTube() },
                enabled = mainUi.ytSignedIn && mainUi.savedBroadcast != null && !mainUi.goLiveStarting && !liveUi.bitrateTooLowFor1080p && !liveUi.bitrateTooHighFor1080p && !liveUi.bitrateTooHighFor720p,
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
                        mainUi.goLiveStarting -> "Starting…"
                        !mainUi.ytSignedIn -> "Connect YouTube to go live"
                        mainUi.savedBroadcast == null -> "Set up livestream to go live"
                        liveUi.bitrateTooLowFor1080p -> "1080p30 needs at least 6 Mbps"
                        liveUi.bitrateTooHighFor1080p -> "1080p30 max is 14 Mbps"
                        liveUi.bitrateTooHighFor720p -> "720p60 max is 10 Mbps"
                        else -> "Go live"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (mainUi.goLiveError != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = mainUi.goLiveError!!,
                    fontSize = 13.sp,
                    color = LiveRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LiveRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }
        } else if ((mainUi.streamMode == StreamService.STREAM_MODE_YOUTUBE && mainUi.connectMethod == StreamService.CONNECT_RTMP) ||
            mainUi.streamMode == StreamService.STREAM_MODE_RTMP
        ) {
            Button(
                onClick = { liveViewModel.goLive() },
                enabled = liveUi.youtubeKey.isNotBlank() && !mainUi.goLiveStarting && !liveUi.bitrateTooLowFor1080p && !liveUi.bitrateTooHighFor1080p && !liveUi.bitrateTooHighFor720p,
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
                        mainUi.goLiveStarting -> "Starting…"
                        liveUi.bitrateTooLowFor1080p -> "1080p30 needs at least 6 Mbps"
                        liveUi.bitrateTooHighFor1080p -> "1080p30 max is 14 Mbps"
                        liveUi.bitrateTooHighFor720p -> "720p60 max is 10 Mbps"
                        else -> "Go live via RTMP"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        }

        if (liveUi.mainTab == "record") {
            if (!mainUi.batteryUnrestricted) {
                Surface(
                    color = CardBg,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Keep recordings from stopping",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Android may stop a long recording to save battery. Open the app info screen, tap Battery, and set it to Unrestricted so a recording is never lost.",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { mainViewModel.requestBatteryUnrestricted() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentRed,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(
                                text = "Open battery settings",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Surface(
                color = CardBg,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = if (recording) "Recording" else "Ready to record",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (recording) {
                            "Saving to ${saveLocationDisplayName(liveUi.recSaveLocation)}" +
                                (serviceState.recordingFileName?.let { " · $it" } ?: "")
                        } else {
                            "Saves a video to ${saveLocationDisplayName(liveUi.recSaveLocation)} — no need to go live."
                        },
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    if (recording) {
                        Spacer(Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            StatItem(
                                label = "Duration",
                                value = formatDuration(serviceState.recordingDurationMs),
                                modifier = Modifier.weight(1f)
                            )
                            StatItem(
                                label = "File size",
                                value = formatBytes(serviceState.recordingBytes),
                                modifier = Modifier.weight(1f)
                            )
                            StatItem(
                                label = "Source",
                                value = if (serviceState.source == StreamService.SOURCE_SCREEN) "Screen" else "Camera",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Resolution",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SegBg, RoundedCornerShape(14.dp))
                            .padding(4.dp)
                    ) {
                        SourceOption(
                            label = "720p",
                            selected = liveUi.recResolution == "720p",
                            onClick = { liveViewModel.setRecResolution("720p") },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "1080p",
                            selected = liveUi.recResolution == "1080p",
                            onClick = { liveViewModel.setRecResolution("1080p") },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "1440p",
                            selected = liveUi.recResolution == "1440p",
                            onClick = { liveViewModel.setRecResolution("1440p") },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Native",
                            selected = liveUi.recResolution == "native",
                            onClick = { liveViewModel.setRecResolution("native") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Native records at your phone's screen resolution.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Orientation",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SegBg, RoundedCornerShape(14.dp))
                            .padding(4.dp)
                    ) {
                        SourceOption(
                            label = "Auto",
                            selected = liveUi.recOrientation == StreamService.REC_ORIENT_AUTO,
                            onClick = { liveViewModel.setRecOrientation(StreamService.REC_ORIENT_AUTO) },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Portrait",
                            selected = liveUi.recOrientation == StreamService.REC_ORIENT_PORTRAIT,
                            onClick = { liveViewModel.setRecOrientation(StreamService.REC_ORIENT_PORTRAIT) },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Landscape",
                            selected = liveUi.recOrientation == StreamService.REC_ORIENT_LANDSCAPE,
                            onClick = { liveViewModel.setRecOrientation(StreamService.REC_ORIENT_LANDSCAPE) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Auto matches the phone's current orientation when you press Record.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Frame rate",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SegBg, RoundedCornerShape(14.dp))
                            .padding(4.dp)
                    ) {
                        SourceOption(
                            label = "60 fps",
                            selected = liveUi.recFps == 60,
                            onClick = { liveViewModel.setRecFps(60) },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "30 fps",
                            selected = liveUi.recFps == 30,
                            onClick = { liveViewModel.setRecFps(30) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Bitrate",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CardBg, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Slider(
                            value = liveUi.recBitrateMbps.toFloat(),
                            onValueChange = { liveViewModel.setRecBitrateMbps(it) },
                            onValueChangeFinished = { liveViewModel.persistRecSettings() },
                            valueRange = 4f..16f,
                            steps = 11,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = AccentRed,
                                activeTrackColor = AccentRed,
                                inactiveTrackColor = Border
                            )
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "${liveUi.recBitrateMbps} Mbps",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentText,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(72.dp)
                        )
                    }
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Codec",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SegBg, RoundedCornerShape(14.dp))
                            .padding(4.dp)
                    ) {
                        SourceOption(
                            label = "H.264",
                            selected = liveUi.recCodec == StreamService.REC_CODEC_H264,
                            onClick = { liveViewModel.setRecCodec(StreamService.REC_CODEC_H264) },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "H.265",
                            selected = liveUi.recCodec == StreamService.REC_CODEC_H265,
                            onClick = { liveViewModel.setRecCodec(StreamService.REC_CODEC_H265) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (liveUi.recCodec == StreamService.REC_CODEC_H265) "For smaller video sizes." else "For better compatibility.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Sound",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SegBg, RoundedCornerShape(14.dp))
                            .padding(4.dp)
                    ) {
                        SourceOption(
                            label = "Internal + Mic",
                            selected = liveUi.effectiveRecAudioSource == StreamService.AUDIO_INTERNAL_MIC,
                            onClick = { liveViewModel.setRecAudioSource(StreamService.AUDIO_INTERNAL_MIC) },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            enabled = liveUi.source == StreamService.SOURCE_SCREEN
                        )
                        SourceOption(
                            label = "Internal only",
                            selected = liveUi.effectiveRecAudioSource == StreamService.AUDIO_INTERNAL,
                            onClick = { liveViewModel.setRecAudioSource(StreamService.AUDIO_INTERNAL) },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            enabled = liveUi.source == StreamService.SOURCE_SCREEN
                        )
                        SourceOption(
                            label = "Mic only",
                            selected = liveUi.effectiveRecAudioSource == StreamService.AUDIO_MIC,
                            onClick = { liveViewModel.setRecAudioSource(StreamService.AUDIO_MIC) },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp
                        )
                    }
                    if (liveUi.source == StreamService.SOURCE_CAMERA) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Internal audio needs screen capture.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (!recording) {
                Column {
                    Text(
                        text = "Save to",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CardBg, RoundedCornerShape(14.dp))
                            .clickable { pickSaveFolderLauncher.launch(null) }
                            .padding(14.dp)
                    ) {
                        Text(
                            text = saveLocationDisplayName(liveUi.recSaveLocation),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Change",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentText
                        )
                    }
                }
            }

            if (recording) {
                Button(
                    onClick = { liveViewModel.stop() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CardBg,
                        contentColor = LiveRed
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text("Stop recording", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (!mainUi.permissionsGranted) {
                Button(
                    onClick = { mainViewModel.requestPermissionsIfNeeded() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text("Allow camera & microphone", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "Camera and microphone access is needed to record.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            } else {
                Button(
                    onClick = { liveViewModel.record() },
                    enabled = !mainUi.recordStarting,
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
                        text = if (mainUi.recordStarting) "Starting…" else "Record",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        serviceState.error?.let { error ->
            Text(
                text = error,
                fontSize = 13.sp,
                color = LiveRed,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LiveRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            )
        }

        serviceState.recordingSaved?.let { saved ->
            Spacer(Modifier.height(12.dp))
            Text(
                text = saved,
                fontSize = 13.sp,
                color = TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardBg, RoundedCornerShape(12.dp))
                    .padding(12.dp)
            )
        }

        Spacer(Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Terms of Service",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = AccentText,
                modifier = Modifier.clickable { mainViewModel.openLegalPage("/terms") }
            )
            Text(
                text = "  ·  ",
                fontSize = 13.sp,
                color = TextSecondary
            )
            Text(
                text = "Privacy Policy",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = AccentText,
                modifier = Modifier.clickable { mainViewModel.openLegalPage("/privacy") }
            )
        }
    }
}
