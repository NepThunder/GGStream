package com.ggstream.ui.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun RecordActionSection(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    val recording = serviceState.isRecording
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
