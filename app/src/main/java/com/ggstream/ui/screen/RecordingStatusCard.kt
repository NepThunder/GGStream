package com.ggstream.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.CardBg
import com.ggstream.StreamService
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel

@Composable
fun RecordingStatusCard(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    val recording = serviceState.isRecording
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
                        label = if (serviceState.isRecordingPaused) "Paused" else "Duration",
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
}
