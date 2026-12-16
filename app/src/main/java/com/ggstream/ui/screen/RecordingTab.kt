package com.ggstream.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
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
import com.ggstream.CardBg
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun RecordingTab(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    val recording = serviceState.isRecording

    if (!mainUi.batteryUnrestricted) {
        BatteryBanner(mainViewModel)
    }

    RecordingStatusCard(liveViewModel)

    if (!recording) {
        RecResolutionSection(liveViewModel)
    }

    if (!recording) {
        RecOrientationSection(liveViewModel)
    }

    if (!recording) {
        RecFrameRateSection(liveViewModel)
    }

    if (!recording) {
        RecBitrateSection(liveViewModel)
    }

    if (!recording) {
        RecCodecSection(liveViewModel)
    }

    if (!recording) {
        RecSoundSection(liveViewModel)
    }

    if (!recording) {
        RecSaveToSection(liveViewModel)
    }

    RecordActionSection(mainViewModel, liveViewModel)
}

@Composable
private fun BatteryBanner(
    mainViewModel: MainViewModel
) {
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
                text = "Android may stop a long recording to save battery. Open the app info screen, tap Battery, and set it to Unrestricted so recordings are not cut short.",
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
