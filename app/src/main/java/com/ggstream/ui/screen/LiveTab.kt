package com.ggstream.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.ggstream.StreamService
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel

@Composable
fun LiveTab(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val mainUi by mainViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    val live = serviceState.isStreaming
    val recording = serviceState.isRecording

    LiveStatusCard(liveViewModel)

    if (!live && !recording) {
        QualitySection(liveViewModel)
    }

    if (!live && !recording) {
        OrientationSection(liveViewModel)
    }

    if (!live && !recording) {
        BitrateSection(liveViewModel)
    }

    if (!live && !recording) {
        SourceSection(liveViewModel)
    }

    if (!live && !recording) {
        LiveSoundSection(liveViewModel)
    }

    if (!live && mainUi.streamMode == StreamService.STREAM_MODE_YOUTUBE) {
        ConnectSection(mainViewModel, liveViewModel)
    }

    GoLiveSection(mainViewModel, liveViewModel)
}
