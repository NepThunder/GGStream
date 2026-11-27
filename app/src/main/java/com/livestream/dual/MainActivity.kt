package com.livestream.dual

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()
        setContent {
            LiveStreamScreen(
                onStart = { youtubeUrl, youtubeKey, tiktokUrl, tiktokKey ->
                    val intent = Intent(this, StreamService::class.java).apply {
                        action = StreamService.ACTION_START
                        putExtra(StreamService.EXTRA_YOUTUBE_URL, youtubeUrl)
                        putExtra(StreamService.EXTRA_YOUTUBE_KEY, youtubeKey)
                        putExtra(StreamService.EXTRA_TIKTOK_URL, tiktokUrl)
                        putExtra(StreamService.EXTRA_TIKTOK_KEY, tiktokKey)
                    }
                    ContextCompat.startForegroundService(this, intent)
                },
                onStop = {
                    val intent = Intent(this, StreamService::class.java).apply {
                        action = StreamService.ACTION_STOP
                    }
                    startService(intent)
                }
            )
        }
    }

    private fun requestPermissionsIfNeeded() {
        val needed = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
}

@Composable
fun LiveStreamScreen(
    onStart: (String, String, String, String) -> Unit,
    onStop: () -> Unit
) {
    val state by StreamService.state.collectAsState()
    var youtubeUrl by remember { mutableStateOf("rtmp://a.rtmp.youtube.com/live2") }
    var youtubeKey by remember { mutableStateOf("") }
    var tiktokUrl by remember { mutableStateOf("rtmp://rtmp-push.tiktok.com/live") }
    var tiktokKey by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Live Stream — YouTube + TikTok")
        OutlinedTextField(
            value = youtubeUrl,
            onValueChange = { youtubeUrl = it },
            label = { Text("YouTube RTMP URL") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = youtubeKey,
            onValueChange = { youtubeKey = it },
            label = { Text("YouTube stream key") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = tiktokUrl,
            onValueChange = { tiktokUrl = it },
            label = { Text("TikTok RTMP URL") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = tiktokKey,
            onValueChange = { tiktokKey = it },
            label = { Text("TikTok stream key") },
            modifier = Modifier.fillMaxWidth()
        )
        if (state.isStreaming) {
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                Text("Stop streaming")
            }
        } else {
            Button(
                onClick = { onStart(youtubeUrl, youtubeKey, tiktokUrl, tiktokKey) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Start streaming")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Status: " + if (state.isStreaming) "LIVE" else "Idle")
        Text("YouTube: ${state.youtubeState} — ${state.youtubeBytes} bytes")
        Text("TikTok: ${state.tiktokState} — ${state.tiktokBytes} bytes")
        Text("Audio frames: ${state.audioFrames}")
        state.error?.let { Text("Error: $it") }
        Spacer(Modifier.height(8.dp))
        Text("YouTube: 1280x720 @30fps, 4500 kbps. TikTok: 720x1280 @30fps, 3500 kbps. Audio: 128 kbps, 44.1 kHz.")
    }
}
