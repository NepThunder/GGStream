package com.ggstream.ui.screen

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
        Text(
            text = "CHAT",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary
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
        Text(
            text = "Lower means more see-through over your game. " +
                "It applies to the chat panel and the minimized bubble, " +
                "right away, even while live.",
            fontSize = 13.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(16.dp))
        ChatOpacityPreview(chatOpacity)
        Spacer(Modifier.height(28.dp))
        Text(
            text = "DIAGNOSTICS",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary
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
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Records stream stats, bitrate changes and crashes. " +
                "If something goes wrong, share the logs so the " +
                "problem can be found.",
            fontSize = 13.sp,
            color = TextSecondary
        )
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
