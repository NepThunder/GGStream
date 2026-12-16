package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.LiveRed
import com.ggstream.SegBg
import com.ggstream.StreamService
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel

@Composable
fun QualitySection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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

@Composable
fun OrientationSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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
                label = "Horizontal",
                selected = liveUi.streamOrientation == StreamService.STREAM_ORIENT_HORIZONTAL,
                onClick = { liveViewModel.setStreamOrientation(StreamService.STREAM_ORIENT_HORIZONTAL) },
                modifier = Modifier.weight(1f)
            )
            SourceOption(
                label = "Vertical",
                selected = liveUi.streamOrientation == StreamService.STREAM_ORIENT_VERTICAL,
                onClick = { liveViewModel.setStreamOrientation(StreamService.STREAM_ORIENT_VERTICAL) },
                modifier = Modifier.weight(1f)
            )
        }
        if (liveUi.streamOrientation == StreamService.STREAM_ORIENT_VERTICAL) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Vertical 9:16 for YouTube Shorts. Hold your phone upright while streaming.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun BitrateSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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
                text = "1080p needs at least 6 Mbps. YouTube recommends 14 Mbps.",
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

@Composable
fun SourceSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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

@Composable
fun LiveSoundSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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
