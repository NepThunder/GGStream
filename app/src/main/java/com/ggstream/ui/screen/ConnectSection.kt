package com.ggstream.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.Border
import com.ggstream.CardBg
import com.ggstream.FieldBg
import com.ggstream.StreamService
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.YouTubeLiveManager
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun ConnectSection(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val liveUi by liveViewModel.uiState.collectAsState()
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
