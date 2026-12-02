package com.ggstream.ui.screen

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentText
import com.ggstream.CardBg
import com.ggstream.SegBg
import com.ggstream.StreamService
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel

@Composable
fun RecSoundSection(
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

@Composable
fun RecSaveToSection(
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()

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
