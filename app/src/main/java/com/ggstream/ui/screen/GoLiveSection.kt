package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.AccentRedDark
import com.ggstream.CardBg
import com.ggstream.LiveRed
import com.ggstream.StreamService
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun GoLiveSection(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val liveUi by liveViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    val live = serviceState.isStreaming
    val recording = serviceState.isRecording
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
