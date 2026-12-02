package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.AccentText
import com.ggstream.Border
import com.ggstream.CardBg
import com.ggstream.SegBg
import com.ggstream.StreamService
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel

@Composable
fun RecResolutionSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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

@Composable
fun RecOrientationSection(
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

@Composable
fun RecFrameRateSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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

@Composable
fun RecBitrateSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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

@Composable
fun RecCodecSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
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
