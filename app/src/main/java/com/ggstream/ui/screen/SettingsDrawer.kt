package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.FieldBg
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary

@Composable
fun SettingsDrawer(
    chatOpacity: Int,
    onChatOpacityChange: (Int) -> Unit,
    diagnosticsEnabled: Boolean,
    onDiagnosticsChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Text(
            text = "Settings",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Spacer(Modifier.height(24.dp))
        SectionHeading(
            title = "APPEARANCE",
            help = "Dark or light mode. It applies to whichever theme " +
                "is active. Tap the GGStream name at the top to change " +
                "the theme itself."
        )
        Spacer(Modifier.height(14.dp))
        val context = androidx.compose.ui.platform.LocalContext.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(com.ggstream.SegBg, RoundedCornerShape(14.dp))
                .padding(4.dp)
        ) {
            ModeOption(
                label = "Dark",
                selected = com.ggstream.GGTheme.darkMode,
                modifier = Modifier.weight(1f)
            ) { com.ggstream.GGTheme.setDarkMode(context, true) }
            ModeOption(
                label = "Light",
                selected = !com.ggstream.GGTheme.darkMode,
                modifier = Modifier.weight(1f)
            ) { com.ggstream.GGTheme.setDarkMode(context, false) }
        }
        Spacer(Modifier.height(28.dp))
        SectionHeading(
            title = "CHAT",
            help = "How see-through the chat background is while you " +
                "stream. Lower means more of your game shows through. " +
                "It applies live to the chat panel and the minimized bubble."
        )
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Background opacity",
                fontSize = 15.sp,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$chatOpacity%",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AccentRed
            )
        }
        Slider(
            value = chatOpacity.toFloat(),
            onValueChange = { onChatOpacityChange(it.toInt()) },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = AccentRed,
                activeTrackColor = AccentRed,
                inactiveTrackColor = TextSecondary.copy(alpha = 0.3f)
            )
        )
        Spacer(Modifier.height(8.dp))
        ChatOpacityPreview(chatOpacity)
        Spacer(Modifier.height(28.dp))
        SectionHeading(
            title = "DIAGNOSTICS",
            help = "Records stream stats, bitrate changes and crashes. " +
                "If something goes wrong, share the logs so the " +
                "problem can be found."
        )
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Save diagnostic logs",
                fontSize = 15.sp,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            SlidingOnOffToggle(
                checked = diagnosticsEnabled,
                onCheckedChange = onDiagnosticsChange
            )
        }
        Spacer(Modifier.height(12.dp))
        val context = androidx.compose.ui.platform.LocalContext.current
        Button(
            onClick = { shareDiagnostics(context) },
            colors = ButtonDefaults.buttonColors(
                containerColor = FieldBg,
                contentColor = TextPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "Share diagnostic logs",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ChatOpacityPreview(opacityPercent: Int) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF24382A), Color(0xFF3A2F1D), Color(0xFF1A1A24))
                ),
                RoundedCornerShape(16.dp)
            )
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .align(Alignment.CenterEnd)
                .background(
                    Color.Black.copy(alpha = opacityPercent / 100f),
                    RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(Color(0xFFFF3B30), CircleShape)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "128 watching",
                    fontSize = 11.sp,
                    color = Color(0xFFE5E5E5)
                )
            }
            PreviewLine("John", Color(0xFFC084FC), "that lord steal was clean")
            PreviewLine("Tom", Color(0xFFFF6B61), "one more win for mythic")
            PreviewLine("Sia", Color(0xFF4ADE80), "gg wp, next match ranked?")
        }
    }
}

@Composable
private fun PreviewLine(name: String, nameColor: Color, message: String) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Bold)) {
                append(name)
            }
            append(": $message")
        },
        fontSize = 13.sp,
        color = Color.White
    )
}

private fun shareDiagnostics(context: android.content.Context) {
    val dir = com.ggstream.Diagnostics.reportDir() ?: return
    val files = listOf("events.log", "latest.txt")
        .map { java.io.File(dir, it) }
        .filter { it.exists() && it.length() > 0 }
    if (files.isEmpty()) {
        android.widget.Toast.makeText(
            context, "No diagnostic logs yet", android.widget.Toast.LENGTH_SHORT
        ).show()
        return
    }
    val uris = ArrayList(files.map {
        androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", it
        )
    })
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
        type = "text/plain"
        putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
        putExtra(android.content.Intent.EXTRA_SUBJECT, "GGStream diagnostic logs")
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        android.content.Intent.createChooser(intent, "Share diagnostic logs")
    )
}

@Composable
private fun SectionHeading(title: String, help: String) {
    var showHelp by remember { mutableStateOf(false) }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary
            )
            Spacer(Modifier.width(7.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(17.dp)
                    .background(
                        if (showHelp) AccentRed else Color.Transparent,
                        CircleShape
                    )
                    .border(1.5.dp, AccentRed, CircleShape)
                    .clickable { showHelp = !showHelp }
            ) {
                Text(
                    text = "?",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (showHelp) Color(0xFF171310) else AccentRed,
                    style = androidx.compose.ui.text.TextStyle(
                        lineHeight = 11.sp,
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(
                            includeFontPadding = false
                        )
                    )
                )
            }
        }
        if (showHelp) {
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopStart,
                offset = androidx.compose.ui.unit.IntOffset(0, 64),
                onDismissRequest = { showHelp = false },
                properties = androidx.compose.ui.window.PopupProperties(
                    focusable = true,
                    dismissOnClickOutside = true,
                    dismissOnBackPress = true
                )
            ) {
                Box(
                    modifier = Modifier
                        .width(260.dp)
                        .background(FieldBg, RoundedCornerShape(12.dp))
                        .border(
                            1.dp,
                            AccentRed.copy(alpha = 0.35f),
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 13.dp, vertical = 11.dp)
                ) {
                    Text(
                        text = help,
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeOption(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(
                if (selected) com.ggstream.SegSel else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 9.dp)
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) com.ggstream.SegSelText else TextSecondary
        )
    }
}
