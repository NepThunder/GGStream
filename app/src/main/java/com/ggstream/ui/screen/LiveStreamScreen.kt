package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentText
import com.ggstream.Bg
import com.ggstream.CardBg
import com.ggstream.LiveRed
import com.ggstream.SegBg
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary
import com.ggstream.ui.viewmodel.LiveStreamViewModel
import com.ggstream.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@Composable
fun LiveStreamScreen(
    mainViewModel: MainViewModel,
    liveViewModel: LiveStreamViewModel
) {
    val liveUi by liveViewModel.uiState.collectAsState()
    val mainUi by mainViewModel.uiState.collectAsState()
    val serviceState by liveViewModel.streamState.collectAsState()
    // Persist the live quality and bitrate as they change, so a custom
    // bitrate survives leaving this screen (the setup screen replaces
    // it, which drops its remembered state) and the next launch.
    LaunchedEffect(liveUi.quality, liveUi.bitrateKbps) {
        liveViewModel.persistQualityAndBitrate(liveUi.quality, liveUi.bitrateKbps)
    }
    val live = serviceState.isStreaming
    val recording = serviceState.isRecording
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Follow the drawer itself, including mid-drag: offset runs
    // from -drawerWidth (closed) to 0 (open).
    val drawerWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        320.dp.toPx()
    }
    val drawerOffset = drawerState.currentOffset
    val menuFraction = if (drawerOffset.isNaN()) {
        if (drawerState.isOpen) 1f else 0f
    } else {
        (1f + drawerOffset / drawerWidthPx).coerceIn(0f, 1f)
    }

    Box(modifier = Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Bg,
                modifier = Modifier.width(320.dp)
            ) {
                SettingsDrawer(
                    chatOpacity = mainUi.chatOpacity,
                    onChatOpacityChange = { mainViewModel.setChatOpacity(it) },
                    diagnosticsEnabled = mainUi.diagnosticsEnabled,
                    onDiagnosticsChange = { mainViewModel.setDiagnosticsEnabled(it) }
                )
            }
        }
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Fixed header: hamburger, GGStream and the status pill
        // stay put while the content below scrolls.
        Box(
            modifier = Modifier.padding(
                start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp
            )
        ) {
            ScreenHeader(
                live = live,
                recording = recording,
                onCycleTheme = { mainViewModel.cycleTheme() }
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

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
            LiveTab(mainViewModel, liveViewModel)
        }

        if (liveUi.mainTab == "record") {
            RecordingTab(mainViewModel, liveViewModel)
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

        // A finished recording's saved-file line is not shown while a
        // live stream is running — it belongs to the previous recording,
        // not the live UI.
        if (!live) {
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
    }
    // The icon stays in its header spot until the drawer edge
    // reaches it, then rides inside the edge. Morphing starts
    // only once it is inside, so it never floats over the scrim
    // half-turned into a cross.
    val iconOffsetX = maxOf(14f, 320f * menuFraction - 54f)
    val morphFraction = ((menuFraction - 0.53f) / 0.47f).coerceIn(0f, 1f)
    AnimatedMenuIcon(
        fraction = morphFraction,
        onClick = {
            scope.launch {
                if (drawerState.isOpen) drawerState.close()
                else drawerState.open()
            }
        },
        modifier = Modifier
            .statusBarsPadding()
            .padding(top = 20.dp)
            .offset(x = iconOffsetX.dp)
    )
    }
}
