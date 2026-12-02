package com.ggstream

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var permissionsGranted by mutableStateOf(false)
    private var batteryUnrestricted by mutableStateOf(false)
    private var ytSignedIn by mutableStateOf(false)
    private var ytChannel by mutableStateOf<ChatManager.ChannelInfo?>(null)
    private var overlayGranted by mutableStateOf(false)
    private var chatEnabled by mutableStateOf(true)
    private var chatError by mutableStateOf<String?>(null)
    private var streamMode by mutableStateOf(StreamService.STREAM_MODE_YOUTUBE)
    private var connectMethod by mutableStateOf(StreamService.CONNECT_YOUTUBE)
    private var audioSource by mutableStateOf(StreamService.AUDIO_MIC)
    private var savedBroadcast by mutableStateOf<SavedBroadcast?>(null)
    private var showLivestreamSetup by mutableStateOf(false)
    private var goLiveError by mutableStateOf<String?>(null)
    private var goLiveStarting by mutableStateOf(false)
    private var recordStarting by mutableStateOf(false)
    private var pendingAction = "stream"
    private var pendingYoutubeUrl = ""
    private var pendingYoutubeKey = ""
    private var pendingAudioSource = StreamService.AUDIO_MIC
    private var pendingQuality = StreamService.QUALITY_720P60
    private var pendingBitrateKbps = 8000
    private var pendingRecResolution = "720p"
    private var pendingRecFps = 60
    private var pendingRecBitrateKbps = 8000
    private var pendingRecCodec = StreamService.REC_CODEC_H265
    private var pendingRecAudioSource = StreamService.AUDIO_MIC
    private var pendingRecSaveLocation = "Movies/LiveStream"
    private var pendingRecOrientation = StreamService.REC_ORIENT_AUTO

    private val prefs by lazy { SecurePrefs.prefs(this) }

    private fun savedStreamKey(): String = prefs.getString("youtube_key", "") ?: ""
    private fun savedQuality(): String =
        prefs.getString("quality", StreamService.QUALITY_720P60) ?: StreamService.QUALITY_720P60
    private fun savedBitrateKbps(): Int = prefs.getInt("bitrate_kbps", 0)
    private fun savedChatEnabled(): Boolean = prefs.getBoolean("chat_overlay_enabled", true)
    private fun savedStreamMode(): String {
        val stored = prefs.getString("stream_mode", null)
        // The old RTMP mode now lives under the YouTube tab.
        if (stored == StreamService.STREAM_MODE_RTMP) return StreamService.STREAM_MODE_YOUTUBE
        return stored ?: StreamService.STREAM_MODE_YOUTUBE
    }

    private fun saveStreamMode(mode: String) {
        prefs.edit().putString("stream_mode", mode).apply()
    }

    private fun savedConnectMethod(): String {
        val stored = prefs.getString("connect_method", null)
        if (stored != null) return stored
        return when {
            YouTubeLiveManager.getSavedBroadcast(this) != null -> StreamService.CONNECT_YOUTUBE
            YouTubeAuth.isSignedIn(this) -> StreamService.CONNECT_YOUTUBE
            savedStreamKey().isNotBlank() -> StreamService.CONNECT_RTMP
            else -> StreamService.CONNECT_YOUTUBE
        }
    }

    private fun saveConnectMethod(method: String) {
        prefs.edit().putString("connect_method", method).apply()
    }

    private fun savedAudioSource(): String {
        val stored = prefs.getString("audio_source", null)
        return if (stored == StreamService.AUDIO_INTERNAL ||
            stored == StreamService.AUDIO_INTERNAL_MIC
        ) {
            stored
        } else {
            StreamService.AUDIO_MIC
        }
    }

    private fun saveAudioSource(source: String) {
        prefs.edit().putString("audio_source", source).apply()
    }

    private fun savedRecResolution(): String =
        prefs.getString("rec_resolution", "720p") ?: "720p"
    private fun savedRecFps(): Int = prefs.getInt("rec_fps", 60)
    private fun savedRecBitrateKbps(): Int = prefs.getInt("rec_bitrate_kbps", 8000)
    private fun savedRecCodec(): String =
        prefs.getString("rec_codec", StreamService.REC_CODEC_H265) ?: StreamService.REC_CODEC_H265
    private fun savedRecAudioSource(): String {
        val stored = prefs.getString("rec_audio_source", null)
        return if (stored == StreamService.AUDIO_INTERNAL ||
            stored == StreamService.AUDIO_INTERNAL_MIC
        ) {
            stored
        } else {
            StreamService.AUDIO_MIC
        }
    }
    private fun savedRecSaveLocation(): String =
        prefs.getString("rec_save_location", "Movies/LiveStream") ?: "Movies/LiveStream"
    private fun savedRecOrientation(): String =
        prefs.getString("rec_orientation", StreamService.REC_ORIENT_AUTO) ?: StreamService.REC_ORIENT_AUTO

    private fun saveRecSettings(
        resolution: String,
        fps: Int,
        bitrateKbps: Int,
        codec: String,
        audioSource: String,
        saveLocation: String,
        orientation: String = StreamService.REC_ORIENT_AUTO
    ) {
        prefs.edit()
            .putString("rec_resolution", resolution)
            .putInt("rec_fps", fps)
            .putInt("rec_bitrate_kbps", bitrateKbps)
            .putString("rec_codec", codec)
            .putString("rec_audio_source", audioSource)
            .putString("rec_save_location", saveLocation)
            .putString("rec_orientation", orientation)
            .apply()
    }

    private fun openLegalPage(path: String) {
        CustomTabsIntent.Builder().build()
            .launchUrl(this, Uri.parse("https://ggstream.netlify.app$path"))
    }

    private fun cycleTheme() {
        val next = GGTheme.cycle(this)
        Toast.makeText(this, "Theme: ${next.displayName}", Toast.LENGTH_SHORT).show()
    }

    private fun defaultBitrateKbps(quality: String): Int =
        if (quality == StreamService.QUALITY_1080P30) 14000 else 8000

    private fun saveStreamSettings(key: String, quality: String, bitrateKbps: Int) {
        prefs.edit().putString("youtube_key", key).putString("quality", quality)
            .putInt("bitrate_kbps", bitrateKbps).apply()
    }

    private fun saveQualityAndBitrate(quality: String, bitrateKbps: Int) {
        prefs.edit().putString("quality", quality)
            .putInt("bitrate_kbps", bitrateKbps).apply()
    }

    private fun saveChatEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("chat_overlay_enabled", enabled).apply()
        val intent = Intent(this, StreamService::class.java).apply {
            action = StreamService.ACTION_SET_CHAT_ENABLED
            putExtra(StreamService.EXTRA_CHAT_ENABLED, enabled)
        }
        startService(intent)
    }

    private fun refreshChatState() {
        ytSignedIn = YouTubeAuth.isSignedIn(this)
        overlayGranted = Settings.canDrawOverlays(this)
        chatEnabled = savedChatEnabled()
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun launchWebAuth() {
        chatError = null
        ytChannel = null
        ChatManager.clearChannel()
        val verifier = YouTubeAuth.generateCodeVerifier()
        val state = YouTubeAuth.generateState()
        YouTubeAuth.saveAuthRequest(this, verifier, state)
        val uri = YouTubeAuth.buildAuthUri(YouTubeAuth.codeChallenge(verifier), state)
        Log.d("YouTubeAuth", "Launching web sign-in")
        CustomTabsIntent.Builder().build().launchUrl(this, uri)
    }

    private fun handleOAuthRedirect(intent: Intent?) {
        val data = intent?.data ?: return
        // S7: only accept the https App Link redirect, delivered as a VIEW intent.
        if (data.scheme != "https") return
        if (intent?.action != Intent.ACTION_VIEW) return
        if (data.host != "ggstream.netlify.app" || data.path != "/oauth2callback") return
        val error = data.getQueryParameter("error")
        if (error != null) {
            Log.e("YouTubeAuth", "OAuth redirect error: $error")
            chatError = "YouTube sign-in failed: $error"
            return
        }
        val code = data.getQueryParameter("code") ?: return
        val (verifier, savedState) = YouTubeAuth.peekAuthRequest(this)
        val returnedState = data.getQueryParameter("state")
        if (verifier == null || savedState == null) {
            Log.e("YouTubeAuth", "OAuth redirect with no saved auth request — ignoring")
            return
        }
        if (returnedState != savedState) {
            // S11: never log any part of the state value.
            Log.e("YouTubeAuth", "OAuth state mismatch — ignoring redirect")
            return
        }
        if (YouTubeAuth.lastHandledCode(this) == code) {
            Log.d("YouTubeAuth", "OAuth code already handled — ignoring duplicate redirect")
            return
        }
        YouTubeAuth.markCodeHandled(this, code)
        YouTubeAuth.clearAuthRequest(this)
        Log.d("YouTubeAuth", "OAuth code received, exchanging for tokens")
        lifecycleScope.launch {
            chatError = "Checking YouTube access…"
            if (YouTubeAuth.exchangeCode(this@MainActivity, code, verifier)) {
                chatError = ChatManager.verifyAccess(this@MainActivity)
            } else {
                // S12: clear the handled mark so a retry can reuse the code.
                YouTubeAuth.clearLastHandledCode(this@MainActivity)
                chatError = "YouTube sign-in failed — please try again."
            }
            refreshChatState()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthRedirect(intent)
    }

    private fun verifyChatAccess() {
        lifecycleScope.launch {
            chatError = "Checking YouTube access…"
            chatError = ChatManager.verifyAccess(this@MainActivity)
            refreshChatState()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { checkPermissions() }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        goLiveStarting = false
        recordStarting = false
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            if (pendingAction == "record") {
                startRecordService(
                    source = StreamService.SOURCE_SCREEN,
                    resolution = pendingRecResolution,
                    fps = pendingRecFps,
                    bitrateKbps = pendingRecBitrateKbps,
                    codec = pendingRecCodec,
                    audioSource = pendingRecAudioSource,
                    saveLocation = pendingRecSaveLocation,
                    orientation = pendingRecOrientation,
                    resultCode = result.resultCode,
                    resultData = result.data
                )
            } else {
                startStreamService(
                    youtubeUrl = pendingYoutubeUrl,
                    youtubeKey = pendingYoutubeKey,
                    source = StreamService.SOURCE_SCREEN,
                    quality = pendingQuality,
                    bitrateKbps = pendingBitrateKbps,
                    audioSource = pendingAudioSource,
                    resultCode = result.resultCode,
                    resultData = result.data
                )
            }
        } else {
            val retryHint = if (pendingAction == "record") "Tap Record to try again." else "Tap Go live to try again."
            StreamService.updateState {
                it.copy(
                    isStreaming = false,
                    isRecording = false,
                    error = "Screen capture permission was denied. $retryHint"
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Diagnostics disabled 2026-12-01 (main-thread overhead check).
        // Uncomment to re-enable the always-on crash/ANR reporter.
        // Diagnostics.init(this)
        GGTheme.load(this)
        checkPermissions()
        requestPermissionsIfNeeded()
        refreshChatState()
        streamMode = savedStreamMode()
        connectMethod = savedConnectMethod()
        audioSource = savedAudioSource()
        savedBroadcast = YouTubeLiveManager.getSavedBroadcast(this)
        handleOAuthRedirect(intent)
        if (YouTubeAuth.isSignedIn(this) && ChatManager.channel.value == null) {
            verifyChatAccess()
        }
        setContent {
            MaterialTheme(colorScheme = AppColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Bg
                ) {
                    val channel by ChatManager.channel.collectAsState()
                    LaunchedEffect(channel) {
                        ytChannel = channel
                    }
                    if (showLivestreamSetup) {
                        CreateLivestreamScreen(
                            savedBroadcast = savedBroadcast,
                            onBack = { showLivestreamSetup = false },
                            onSaved = { broadcast ->
                                savedBroadcast = broadcast
                                showLivestreamSetup = false
                            },
                            onBroadcastDeleted = { id ->
                                if (savedBroadcast?.id == id) {
                                    YouTubeLiveManager.clearBroadcast(this)
                                    savedBroadcast = null
                                }
                            }
                        )
                    } else {
                        LiveStreamScreen(
                            permissionsGranted = permissionsGranted,
                            initialYoutubeKey = savedStreamKey(),
                            initialQuality = savedQuality(),
                            initialBitrateKbps = savedBitrateKbps(),
                            ytSignedIn = ytSignedIn,
                            ytChannel = ytChannel,
                            overlayGranted = overlayGranted,
                            chatEnabled = chatEnabled,
                            chatError = chatError,
                            streamMode = streamMode,
                            connectMethod = connectMethod,
                            savedBroadcast = savedBroadcast,
                            goLiveError = goLiveError,
                            goLiveStarting = goLiveStarting,
                            recordStarting = recordStarting,
                            onModeChange = { mode ->
                                streamMode = mode
                                saveStreamMode(mode)
                                goLiveError = null
                            },
                            onConnectMethodChange = { method ->
                                connectMethod = method
                                saveConnectMethod(method)
                            },
                            onQualityAndBitrateChange = { q, kbps ->
                                saveQualityAndBitrate(q, kbps)
                            },
                            initialAudioSource = audioSource,
                            onAudioSourceChange = { source ->
                                audioSource = source
                                saveAudioSource(source)
                            },
                            onOpenLivestreamSetup = { showLivestreamSetup = true },
                            onCycleTheme = { cycleTheme() },
                            onOpenTerms = { openLegalPage("/terms") },
                            onOpenPrivacy = { openLegalPage("/privacy") },
                            initialRecResolution = savedRecResolution(),
                            initialRecFps = savedRecFps(),
                            initialRecBitrateKbps = savedRecBitrateKbps(),
                            initialRecCodec = savedRecCodec(),
                            initialRecAudioSource = savedRecAudioSource(),
                            initialRecSaveLocation = savedRecSaveLocation(),
                            initialRecOrientation = savedRecOrientation(),
                            onRecSettingsChange = { resolution, fps, bitrateKbps, codec, audioSource, saveLocation, orientation ->
                                saveRecSettings(resolution, fps, bitrateKbps, codec, audioSource, saveLocation, orientation)
                            },
                            onConnectYouTube = { launchWebAuth() },
                            onDisconnectYouTube = {
                                // S5: revoke server-side, then drop the in-memory
                                // token and stop the chat poll loop.
                                lifecycleScope.launch {
                                    YouTubeAuth.revokeAndSignOut(this@MainActivity)
                                    ChatManager.stop()
                                    ChatManager.clearChannel()
                                    chatError = null
                                    ytChannel = null
                                    refreshChatState()
                                }
                            },
                            onSwitchChannel = { launchWebAuth() },
                            onAllowOverlay = { openOverlaySettings() },
                            onToggleChat = { enabled ->
                                chatEnabled = enabled
                                saveChatEnabled(enabled)
                            },
                            onRequestPermissions = { requestPermissionsIfNeeded() },
                            batteryUnrestricted = batteryUnrestricted,
                            onRequestBatteryUnrestricted = { requestBatteryUnrestricted() },
                            onStart = { youtubeUrl, youtubeKey, source, quality, bitrateKbps, audioSource ->
                                if (goLiveStarting) return@LiveStreamScreen
                                goLiveError = null
                                goLiveStarting = true
                                saveStreamSettings(youtubeKey, quality, bitrateKbps)
                                beginGoLive(youtubeUrl, youtubeKey, source, quality, bitrateKbps, audioSource)
                            },
                            onGoLiveYouTube = { source, quality, bitrateKbps, audioSource ->
                                goLiveYouTube(source, quality, bitrateKbps, audioSource)
                            },
                            onRecord = { source, resolution, fps, bitrateKbps, codec, audioSource, saveLocation, orientation ->
                                beginRecording(source, resolution, fps, bitrateKbps, codec, audioSource, saveLocation, orientation)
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
            }
        }
    }

    private fun beginGoLive(
        youtubeUrl: String,
        youtubeKey: String,
        source: String,
        quality: String,
        bitrateKbps: Int,
        audioSource: String
    ) {
        // S1: never start a stream over cleartext RTMP for a YouTube host.
        val secureUrl = YouTubeLiveManager.toRtmps(youtubeUrl)
        pendingAction = "stream"
        if (source == StreamService.SOURCE_SCREEN) {
            pendingYoutubeUrl = secureUrl
            pendingYoutubeKey = youtubeKey
            pendingQuality = quality
            pendingBitrateKbps = bitrateKbps
            pendingAudioSource = audioSource
            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        } else {
            startStreamService(
                youtubeUrl = secureUrl,
                youtubeKey = youtubeKey,
                source = StreamService.SOURCE_CAMERA,
                quality = quality,
                bitrateKbps = bitrateKbps,
                audioSource = audioSource
            )
            goLiveStarting = false
        }
    }

    private fun goLiveYouTube(source: String, quality: String, bitrateKbps: Int, audioSource: String) {
        if (goLiveStarting) return
        if (!YouTubeAuth.isSignedIn(this)) {
            goLiveError = "Connect YouTube first, or pick RTMP below and enter a stream key."
            return
        }
        val broadcast = savedBroadcast ?: YouTubeLiveManager.getSavedBroadcast(this)
        if (broadcast == null) {
            goLiveError =
                "Set up your livestream first — add a title, description and thumbnail."
            return
        }
        goLiveError = null
        goLiveStarting = true
        savedBroadcast = broadcast
        beginGoLive(
            youtubeUrl = broadcast.rtmpUrl,
            youtubeKey = broadcast.streamKey,
            source = source,
            quality = quality,
            bitrateKbps = bitrateKbps,
            audioSource = audioSource
        )
    }

    private fun startStreamService(
        youtubeUrl: String,
        youtubeKey: String,
        source: String,
        quality: String = StreamService.QUALITY_720P60,
        bitrateKbps: Int = 0,
        audioSource: String = StreamService.AUDIO_MIC,
        resultCode: Int = 0,
        resultData: Intent? = null
    ) {
        val intent = Intent(this, StreamService::class.java).apply {
            action = StreamService.ACTION_START
            putExtra(StreamService.EXTRA_YOUTUBE_URL, youtubeUrl)
            putExtra(StreamService.EXTRA_YOUTUBE_KEY, youtubeKey)
            putExtra(StreamService.EXTRA_SOURCE, source)
            putExtra(StreamService.EXTRA_QUALITY, quality)
            putExtra(StreamService.EXTRA_BITRATE, bitrateKbps)
            putExtra(StreamService.EXTRA_AUDIO_SOURCE, audioSource)
            if (source == StreamService.SOURCE_SCREEN) {
                putExtra(StreamService.EXTRA_RESULT_CODE, resultCode)
                putExtra(StreamService.EXTRA_RESULT_DATA, resultData)
            }
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun beginRecording(
        source: String,
        resolution: String,
        fps: Int,
        bitrateKbps: Int,
        codec: String,
        audioSource: String,
        saveLocation: String,
        orientation: String = StreamService.REC_ORIENT_AUTO
    ) {
        if (recordStarting) return
        recordStarting = true
        pendingAction = "record"
        if (source == StreamService.SOURCE_SCREEN) {
            pendingRecResolution = resolution
            pendingRecFps = fps
            pendingRecBitrateKbps = bitrateKbps
            pendingRecCodec = codec
            pendingRecAudioSource = audioSource
            pendingRecSaveLocation = saveLocation
            pendingRecOrientation = orientation
            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        } else {
            startRecordService(
                source = StreamService.SOURCE_CAMERA,
                resolution = resolution,
                fps = fps,
                bitrateKbps = bitrateKbps,
                codec = codec,
                audioSource = audioSource,
                saveLocation = saveLocation,
                orientation = orientation
            )
            recordStarting = false
        }
    }

    private fun startRecordService(
        source: String,
        resolution: String = "720p",
        fps: Int = 60,
        bitrateKbps: Int = 8000,
        codec: String = StreamService.REC_CODEC_H265,
        audioSource: String = StreamService.AUDIO_MIC,
        saveLocation: String = "Movies/LiveStream",
        orientation: String = StreamService.REC_ORIENT_AUTO,
        resultCode: Int = 0,
        resultData: Intent? = null
    ) {
        val intent = Intent(this, StreamService::class.java).apply {
            action = StreamService.ACTION_RECORD
            putExtra(StreamService.EXTRA_SOURCE, source)
            putExtra(StreamService.EXTRA_REC_RESOLUTION, resolution)
            putExtra(StreamService.EXTRA_REC_FPS, fps)
            putExtra(StreamService.EXTRA_REC_BITRATE, bitrateKbps)
            putExtra(StreamService.EXTRA_REC_CODEC, codec)
            putExtra(StreamService.EXTRA_AUDIO_SOURCE, audioSource)
            putExtra(StreamService.EXTRA_REC_SAVE_LOCATION, saveLocation)
            putExtra(StreamService.EXTRA_REC_ORIENTATION, orientation)
            if (source == StreamService.SOURCE_SCREEN) {
                putExtra(StreamService.EXTRA_RESULT_CODE, resultCode)
                putExtra(StreamService.EXTRA_RESULT_DATA, resultData)
            }
        }
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onResume() {
        super.onResume()
        StreamService.uiForeground = true
        checkPermissions()
        checkBatteryUnrestricted()
        refreshChatState()
        checkSavedBroadcastFinished()
    }

    override fun onPause() {
        StreamService.uiForeground = false
        super.onPause()
    }

    private fun checkBatteryUnrestricted() {
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
        batteryUnrestricted = powerManager?.isIgnoringBatteryOptimizations(packageName) ?: true
    }

    private fun requestBatteryUnrestricted() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun checkSavedBroadcastFinished() {
        val broadcast = savedBroadcast ?: return
        if (!YouTubeAuth.isSignedIn(this)) return
        lifecycleScope.launch {
            val finished = YouTubeLiveManager.isBroadcastFinished(this@MainActivity, broadcast.id)
            if (finished == true && savedBroadcast?.id == broadcast.id) {
                Log.i("MainActivity", "Saved livestream ${broadcast.id} (${broadcast.title}) is finished — clearing")
                YouTubeLiveManager.clearBroadcast(this@MainActivity)
                savedBroadcast = null
            }
        }
    }

    private fun checkPermissions() {
        permissionsGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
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
private fun PulsingDot() {
    // Pause the animation while the UI is in the background: the infinite
    // transition drives a recomposition every frame, and with the app on
    // the home screen nobody can see the dot. A static dot is drawn
    // instead, so the main thread is not kept busy by an invisible
    // animation.
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    if (!resumed) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(LiveRed, CircleShape)
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "live-dot")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot-alpha"
    )
    Box(
        modifier = Modifier
            .size(10.dp)
            .alpha(alpha)
            .background(LiveRed, CircleShape)
    )
}

@Composable
private fun StatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
    }
}

// Live-stream counters, on their own flow. Collecting them here (instead
// of reading the main screen state) means the 2 s stats refresh recomposes
// only these rows, not the whole Live tab.
@Composable
private fun LiveStatsSection() {
    val stats by StreamService.liveStats.collectAsState()
    Column {
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            StatItem(
                label = "Status",
                value = stats.youtubeState,
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Sent",
                value = formatBytes(stats.youtubeBytes),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Audio frames",
                value = stats.audioFrames.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            StatItem(
                label = "Video frames",
                value = stats.youtubeVideoFrames.toString(),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Dropped",
                value = stats.youtubeDropped.toString(),
                modifier = Modifier.weight(1f)
            )
            StatItem(
                label = "Reconnects",
                value = stats.youtubeReconnects.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        if (stats.youtubeLastError.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stats.youtubeLastError,
                fontSize = 12.sp,
                color = LiveRed
            )
        }
    }
}

@Composable
fun SourceOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    enabled: Boolean = true
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(
                if (selected) SegSel else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> TextSecondary.copy(alpha = 0.4f)
                selected -> SegSelText
                else -> TextSecondary
            },
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun StreamField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    var showSecret by remember { mutableStateOf(false) }
    Column {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = TextSecondary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = TextSecondary.copy(alpha = 0.6f)) },
            singleLine = true,
            visualTransformation = if (secret && !showSecret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            trailingIcon = if (secret) {
                {
                    TextButton(onClick = { showSecret = !showSecret }) {
                        Text(
                            text = if (showSecret) "Hide" else "Show",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                }
            } else null,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = FieldBg,
                unfocusedContainerColor = FieldBg,
                focusedBorderColor = Color(0x33FFFFFF),
                unfocusedBorderColor = Border,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                cursorColor = AccentRed
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun YouTubeAccountCard(
    ytSignedIn: Boolean,
    ytChannel: ChatManager.ChannelInfo?,
    chatError: String?,
    onConnectYouTube: () -> Unit,
    onDisconnectYouTube: () -> Unit,
    onSwitchChannel: () -> Unit
) {
    Column {
        if (!ytSignedIn) {
            Button(
                onClick = onConnectYouTube,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Connect YouTube", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ytChannel != null) {
                    if (ytChannel.avatarUrl != null) {
                        AsyncImage(
                            model = ytChannel.avatarUrl,
                            contentDescription = "Channel avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .background(AccentRed, CircleShape)
                        ) {
                            Text(
                                text = ytChannel.title.firstOrNull()?.toString() ?: "?",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ytChannel?.title ?: "Connected",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ytChannel?.handle != null) {
                        Text(
                            text = ytChannel.handle,
                            fontSize = 13.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onSwitchChannel) {
                        Text(
                            text = "Switch channel",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                    TextButton(onClick = onDisconnectYouTube) {
                        Text(
                            text = "Disconnect",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentRed
                        )
                    }
                }
            }
        }
        if (chatError != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = chatError,
                fontSize = 13.sp,
                color = if (chatError.startsWith("Checking")) TextSecondary else LiveRed
            )
        }
    }
}

@Composable
private fun LiveChatCard(
    overlayGranted: Boolean,
    chatEnabled: Boolean,
    onAllowOverlay: () -> Unit,
    onToggleChat: (Boolean) -> Unit
) {
    Column {
        if (!overlayGranted) {
            Text(
                text = "Live Chat",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAllowOverlay,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FieldBg,
                    contentColor = TextPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Allow floating chat over other apps", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Android needs this permission for the chat window to appear over your game.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Live Chat",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                SlidingOnOffToggle(
                    checked = chatEnabled,
                    onCheckedChange = onToggleChat
                )
            }
        }
    }
}

@Composable
private fun SlidingOnOffToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(110.dp)
            .background(FieldBg, RoundedCornerShape(12.dp))
            .padding(4.dp)
            .clickable { onCheckedChange(!checked) }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
        ) {
            val half = maxWidth / 2
            val offset by animateDpAsState(
                targetValue = if (checked) 0.dp else half,
                animationSpec = tween(250),
                label = "toggleSlide"
            )
            Box(
                modifier = Modifier
                    .offset(x = offset)
                    .width(half)
                    .fillMaxHeight()
                    .background(AccentRed, RoundedCornerShape(9.dp))
            )
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "On",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (checked) Color.White else TextSecondary
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Off",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (checked) TextSecondary else Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectMethodRadio(selected: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .border(
                2.dp,
                if (selected) AccentRed else TextSecondary,
                CircleShape
            )
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(AccentRed, CircleShape)
            )
        }
    }
}

@Composable
fun LiveStreamScreen(
    permissionsGranted: Boolean,
    initialYoutubeKey: String = "",
    initialQuality: String = StreamService.QUALITY_720P60,
    initialBitrateKbps: Int = 0,
    ytSignedIn: Boolean = false,
    ytChannel: ChatManager.ChannelInfo? = null,
    overlayGranted: Boolean = false,
    chatEnabled: Boolean = true,
    chatError: String? = null,
    streamMode: String = StreamService.STREAM_MODE_YOUTUBE,
    connectMethod: String = StreamService.CONNECT_YOUTUBE,
    initialAudioSource: String = StreamService.AUDIO_MIC,
    savedBroadcast: SavedBroadcast? = null,
    goLiveError: String? = null,
    goLiveStarting: Boolean = false,
    recordStarting: Boolean = false,
    onModeChange: (String) -> Unit = {},
    onConnectMethodChange: (String) -> Unit = {},
    onAudioSourceChange: (String) -> Unit = {},
    onQualityAndBitrateChange: (String, Int) -> Unit = { _, _ -> },
    onOpenLivestreamSetup: () -> Unit = {},
    onCycleTheme: () -> Unit = {},
    onOpenTerms: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    initialRecResolution: String = "720p",
    initialRecFps: Int = 60,
    initialRecBitrateKbps: Int = 8000,
    initialRecCodec: String = StreamService.REC_CODEC_H265,
    initialRecAudioSource: String = StreamService.AUDIO_MIC,
    initialRecSaveLocation: String = "Movies/LiveStream",
    initialRecOrientation: String = StreamService.REC_ORIENT_AUTO,
    onRecSettingsChange: (String, Int, Int, String, String, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
    onConnectYouTube: () -> Unit = {},
    onDisconnectYouTube: () -> Unit = {},
    onSwitchChannel: () -> Unit = {},
    onAllowOverlay: () -> Unit = {},
    onToggleChat: (Boolean) -> Unit = {},
    onRequestPermissions: () -> Unit,
    batteryUnrestricted: Boolean = true,
    onRequestBatteryUnrestricted: () -> Unit = {},
    onStart: (String, String, String, String, Int, String) -> Unit,
    onGoLiveYouTube: (String, String, Int, String) -> Unit = { _, _, _, _ -> },
    onRecord: (String, String, Int, Int, String, String, String, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onStop: () -> Unit
) {
    val state by StreamService.state.collectAsState()
    var youtubeUrl by remember { mutableStateOf("rtmps://a.rtmps.youtube.com/live2") }
    var youtubeKey by remember { mutableStateOf(initialYoutubeKey) }
    var source by remember { mutableStateOf(StreamService.SOURCE_SCREEN) }
    var audioSource by remember { mutableStateOf(initialAudioSource) }
    // Internal audio is captured through screen capture, so Camera can only use the mic.
    val effectiveAudioSource = if (source == StreamService.SOURCE_CAMERA) {
        StreamService.AUDIO_MIC
    } else {
        audioSource
    }
    var quality by remember { mutableStateOf(initialQuality) }
    fun defaultKbps(q: String) = if (q == StreamService.QUALITY_1080P30) "14000" else "8000"
    var bitrateText by remember {
        mutableStateOf(
            if (initialBitrateKbps in 2000..20000) {
                // 1080p30 is 6000..14000 Kbps, 720p60 is 2000..10000
                // Kbps; a saved value outside its range is reset to
                // that quality's default.
                val minKbps = if (initialQuality == StreamService.QUALITY_1080P30) 6000 else 2000
                val maxKbps = if (initialQuality == StreamService.QUALITY_1080P30) 14000 else 10000
                if (initialBitrateKbps !in minKbps..maxKbps) defaultKbps(initialQuality)
                else initialBitrateKbps.toString()
            } else defaultKbps(initialQuality)
        )
    }
    val enteredBitrateKbps = bitrateText.toIntOrNull() ?: 0
    // 1080p30 is 6..14 Mbps, 720p60 is 2..10 Mbps.
    val minBitrateKbps = if (quality == StreamService.QUALITY_1080P30) 6000 else 2000
    val maxBitrateKbps = if (quality == StreamService.QUALITY_1080P30) 14000 else 10000
    val bitrateKbps = enteredBitrateKbps.coerceIn(minBitrateKbps, maxBitrateKbps)
    // 1080p30 cannot go live below 6 Mbps or above 14 Mbps, and
    // 720p60 cannot go live above 10 Mbps. An empty field is unset,
    // so only an entered value outside the quality's range blocks
    // Go live.
    val bitrateTooLowFor1080p =
        quality == StreamService.QUALITY_1080P30 && enteredBitrateKbps in 1..5999
    val bitrateTooHighFor1080p =
        quality == StreamService.QUALITY_1080P30 && enteredBitrateKbps > 14000
    val bitrateTooHighFor720p =
        quality == StreamService.QUALITY_720P60 && enteredBitrateKbps > 10000
    // Persist the live quality and bitrate as they change, so a custom
    // bitrate survives leaving this screen (the setup screen replaces
    // it, which drops its remembered state) and the next launch.
    LaunchedEffect(quality, bitrateKbps) {
        onQualityAndBitrateChange(quality, bitrateKbps)
    }
    val live = state.isStreaming
    val recording = state.isRecording
    val liveSource = state.source
    val qualityLabel = if (state.quality == StreamService.QUALITY_1080P30) "1920×1080 @ 30fps" else "1280×720 @ 60fps"

    var mainTab by remember { mutableStateOf("live") }
    var recResolution by remember { mutableStateOf(initialRecResolution) }
    var recFps by remember { mutableStateOf(initialRecFps) }
    var recBitrateMbps by remember { mutableStateOf(initialRecBitrateKbps / 1000) }
    var recCodec by remember { mutableStateOf(initialRecCodec) }
    var recAudioSource by remember { mutableStateOf(initialRecAudioSource) }
    var recSaveLocation by remember { mutableStateOf(initialRecSaveLocation) }
    var recOrientation by remember { mutableStateOf(initialRecOrientation) }
    val effectiveRecAudioSource = if (source == StreamService.SOURCE_CAMERA) {
        StreamService.AUDIO_MIC
    } else {
        recAudioSource
    }
    val recBitrateKbps = (recBitrateMbps * 1000).coerceIn(4000, 16000)
    val recResolutionLabel = run {
        val base = when (recResolution) {
            "1080p" -> "1920×1080"
            "1440p" -> "2560×1440"
            "native" -> "Native"
            else -> "1280×720"
        }
        if (recOrientation == StreamService.REC_ORIENT_PORTRAIT && base != "Native") {
            base.split("×").reversed().joinToString("×")
        } else {
            base
        }
    }
    fun persistRecSettings() {
        onRecSettingsChange(
            recResolution, recFps, recBitrateKbps, recCodec, recAudioSource, recSaveLocation, recOrientation
        )
    }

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
            recSaveLocation = uri.toString()
            persistRecSettings()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .background(AccentRed, RoundedCornerShape(10.dp))
                    .clickable { onCycleTheme() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "GGStream",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
            Spacer(Modifier.weight(1f))
            if (live) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "LIVE",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else if (recording) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "REC",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else {
                Text(
                    text = "YouTube",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    modifier = Modifier
                        .background(CardBg, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SegBg, RoundedCornerShape(14.dp))
                .padding(4.dp)
        ) {
            SourceOption(
                label = "Live stream",
                selected = mainTab == "live",
                onClick = { mainTab = "live" },
                modifier = Modifier.weight(1f),
                enabled = !recording
            )
            SourceOption(
                label = "Recording",
                selected = mainTab == "record",
                onClick = { mainTab = "record" },
                modifier = Modifier.weight(1f),
                enabled = !live
            )
        }

        if (mainTab == "live") {
        Surface(
            color = CardBg,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (live) "You're live" else if (recording) "Recording" else "Ready to go live",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (live) {
                        if (liveSource == StreamService.SOURCE_SCREEN) {
                            "Streaming your screen to YouTube · $qualityLabel"
                        } else {
                            "Streaming to YouTube · $qualityLabel"
                        }
                    } else if (recording) {
                        "Saving to Movies/LiveStream · $qualityLabel" +
                            (state.recordingFileName?.let { " · $it" } ?: "")
                    } else if (source == StreamService.SOURCE_SCREEN) {
                        "Your screen will be captured — start your game after going live."
                    } else {
                        "Camera + mic will stream to your YouTube channel."
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                if (live) {
                    LiveStatsSection()
                }
                if (recording) {
                    Spacer(Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        StatItem(
                            label = "Duration",
                            value = formatDuration(state.recordingDurationMs),
                            modifier = Modifier.weight(1f)
                        )
                        StatItem(
                            label = "File size",
                            value = formatBytes(state.recordingBytes),
                            modifier = Modifier.weight(1f)
                        )
                        StatItem(
                            label = "Source",
                            value = if (state.source == StreamService.SOURCE_SCREEN) "Screen" else "Camera",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (!live && !recording) {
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
                        selected = quality == StreamService.QUALITY_720P60,
                        onClick = {
                            if (quality != StreamService.QUALITY_720P60) {
                                quality = StreamService.QUALITY_720P60
                                if (enteredBitrateKbps !in 2000..10000) bitrateText = "8000"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "1080p30",
                        selected = quality == StreamService.QUALITY_1080P30,
                        onClick = {
                            if (quality != StreamService.QUALITY_1080P30) {
                                quality = StreamService.QUALITY_1080P30
                                if (enteredBitrateKbps !in 6000..14000) bitrateText = "14000"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!live && !recording) {
            Column {
                StreamField(
                    value = bitrateText,
                    onValueChange = { bitrateText = it.filter { c -> c.isDigit() }.take(5) },
                    label = "Bitrate (Kbps)",
                    placeholder = "8000",
                    keyboardType = KeyboardType.Number
                )
                if (quality == StreamService.QUALITY_1080P30 && enteredBitrateKbps in 1..5999) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "1080p needs at least 6 Mbps — YouTube recommends 14 Mbps.",
                        fontSize = 12.sp,
                        color = LiveRed
                    )
                } else if (enteredBitrateKbps in 1..3999) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Below 4 Mbps, fast motion may look blocky.",
                        fontSize = 12.sp,
                        color = LiveRed
                    )
                }
            }
        }

        if (!live && !recording) {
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
                        selected = source == StreamService.SOURCE_SCREEN,
                        onClick = { source = StreamService.SOURCE_SCREEN },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "Camera",
                        selected = source == StreamService.SOURCE_CAMERA,
                        onClick = { source = StreamService.SOURCE_CAMERA },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!live && !recording) {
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
                        selected = effectiveAudioSource == StreamService.AUDIO_INTERNAL_MIC,
                        onClick = {
                            audioSource = StreamService.AUDIO_INTERNAL_MIC
                            onAudioSourceChange(StreamService.AUDIO_INTERNAL_MIC)
                        },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        enabled = source == StreamService.SOURCE_SCREEN
                    )
                    SourceOption(
                        label = "Internal only",
                        selected = effectiveAudioSource == StreamService.AUDIO_INTERNAL,
                        onClick = {
                            audioSource = StreamService.AUDIO_INTERNAL
                            onAudioSourceChange(StreamService.AUDIO_INTERNAL)
                        },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        enabled = source == StreamService.SOURCE_SCREEN
                    )
                    SourceOption(
                        label = "Mic only",
                        selected = effectiveAudioSource == StreamService.AUDIO_MIC,
                        onClick = {
                            audioSource = StreamService.AUDIO_MIC
                            onAudioSourceChange(StreamService.AUDIO_MIC)
                        },
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp
                    )
                }
                if (source == StreamService.SOURCE_CAMERA) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Internal audio needs screen capture.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
        }

        if (!live && !recording) {
            Column {
                Text(
                    text = "Stream to",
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
                        label = "YouTube",
                        selected = streamMode == StreamService.STREAM_MODE_YOUTUBE,
                        onClick = { onModeChange(StreamService.STREAM_MODE_YOUTUBE) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceOption(
                        label = "TikTok",
                        selected = streamMode == StreamService.STREAM_MODE_TIKTOK,
                        onClick = { onModeChange(StreamService.STREAM_MODE_TIKTOK) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (streamMode) {
                        StreamService.STREAM_MODE_YOUTUBE ->
                            "Connect YouTube and go live — no stream key to copy."
                        StreamService.STREAM_MODE_TIKTOK ->
                            "TikTok isn't available yet."
                        else -> "Enter an RTMP URL and stream key yourself."
                    },
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        if (!live && streamMode == StreamService.STREAM_MODE_YOUTUBE) {
            Column {
                Text(
                    text = "How to connect",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = CardBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.5.dp,
                        if (connectMethod == StreamService.CONNECT_YOUTUBE) AccentRed else Border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onConnectMethodChange(StreamService.CONNECT_YOUTUBE) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Connect to YouTube",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Sign in once — the app creates the livestream and handles the stream key.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            ConnectMethodRadio(selected = connectMethod == StreamService.CONNECT_YOUTUBE)
                        }
                        if (connectMethod == StreamService.CONNECT_YOUTUBE) {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "Livestream",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            if (!ytSignedIn) {
                                Text(
                                    text = "Connect YouTube below to create a livestream. Going live then needs no stream key.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            } else if (savedBroadcast != null) {
                                Text(
                                    text = savedBroadcast.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = when (savedBroadcast.privacyStatus) {
                                        YouTubeLiveManager.PRIVACY_PUBLIC -> "Public"
                                        YouTubeLiveManager.PRIVACY_UNLISTED -> "Unlisted"
                                        else -> "Private"
                                    },
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = onOpenLivestreamSetup,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FieldBg,
                                        contentColor = TextPrimary
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Show all", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Text(
                                    text = "No livestream selected. Select a scheduled stream or create a new one — Go live needs a livestream.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = onOpenLivestreamSetup,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FieldBg,
                                        contentColor = TextPrimary
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Select or create a livestream", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            YouTubeAccountCard(
                                ytSignedIn = ytSignedIn,
                                ytChannel = ytChannel,
                                chatError = chatError,
                                onConnectYouTube = onConnectYouTube,
                                onDisconnectYouTube = onDisconnectYouTube,
                                onSwitchChannel = onSwitchChannel
                            )
                            Spacer(Modifier.height(16.dp))
                            LiveChatCard(
                                overlayGranted = overlayGranted,
                                chatEnabled = chatEnabled,
                                onAllowOverlay = onAllowOverlay,
                                onToggleChat = onToggleChat
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = CardBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        1.5.dp,
                        if (connectMethod == StreamService.CONNECT_RTMP) AccentRed else Border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onConnectMethodChange(StreamService.CONNECT_RTMP) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "RTMP",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Paste your own RTMP URL and stream key. No sign-in needed.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            ConnectMethodRadio(selected = connectMethod == StreamService.CONNECT_RTMP)
                        }
                        if (connectMethod == StreamService.CONNECT_RTMP) {
                            Spacer(Modifier.height(14.dp))
                            StreamField(
                                value = youtubeUrl,
                                onValueChange = { youtubeUrl = it },
                                label = "YouTube RTMP URL",
                                placeholder = "rtmps://a.rtmps.youtube.com/live2"
                            )
                            StreamField(
                                value = youtubeKey,
                                onValueChange = { youtubeKey = it },
                                label = "Stream key",
                                placeholder = "Your Stream Key",
                                secret = true
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Your key stays on this device.",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        if (live) {
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CardBg,
                    contentColor = AccentRed
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Stop streaming", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else if (recording) {
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CardBg,
                    contentColor = AccentRed
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Stop recording", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else if (!permissionsGranted) {
            Button(
                onClick = onRequestPermissions,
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
                text = "Camera and microphone access is needed to stream.",
                fontSize = 13.sp,
                color = TextSecondary
            )
        } else if (streamMode == StreamService.STREAM_MODE_YOUTUBE && connectMethod == StreamService.CONNECT_YOUTUBE) {
            Button(
                onClick = { onGoLiveYouTube(source, quality, bitrateKbps, effectiveAudioSource) },
                enabled = ytSignedIn && savedBroadcast != null && !goLiveStarting && !bitrateTooLowFor1080p && !bitrateTooHighFor1080p && !bitrateTooHighFor720p,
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
                    text = when {
                        goLiveStarting -> "Starting…"
                        !ytSignedIn -> "Connect YouTube to go live"
                        savedBroadcast == null -> "Set up livestream to go live"
                        bitrateTooLowFor1080p -> "1080p30 needs at least 6 Mbps"
                        bitrateTooHighFor1080p -> "1080p30 max is 14 Mbps"
                        bitrateTooHighFor720p -> "720p60 max is 10 Mbps"
                        else -> "Go live"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (goLiveError != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = goLiveError,
                    fontSize = 13.sp,
                    color = LiveRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LiveRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }
        } else if ((streamMode == StreamService.STREAM_MODE_YOUTUBE && connectMethod == StreamService.CONNECT_RTMP) ||
            streamMode == StreamService.STREAM_MODE_RTMP
        ) {
            Button(
                onClick = { onStart(youtubeUrl, youtubeKey, source, quality, bitrateKbps, effectiveAudioSource) },
                enabled = youtubeKey.isNotBlank() && !goLiveStarting && !bitrateTooLowFor1080p && !bitrateTooHighFor1080p && !bitrateTooHighFor720p,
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
                    text = when {
                        goLiveStarting -> "Starting…"
                        bitrateTooLowFor1080p -> "1080p30 needs at least 6 Mbps"
                        bitrateTooHighFor1080p -> "1080p30 max is 14 Mbps"
                        bitrateTooHighFor720p -> "720p60 max is 10 Mbps"
                        else -> "Go live via RTMP"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        }

        if (mainTab == "record") {
            if (!batteryUnrestricted) {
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
                            text = "Android may stop a long recording to save battery. Open the app info screen, tap Battery, and set it to Unrestricted so a recording is never lost.",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onRequestBatteryUnrestricted,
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
            Surface(
                color = CardBg,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = if (recording) "Recording" else "Ready to record",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (recording) {
                            "Saving to ${saveLocationDisplayName(recSaveLocation)}" +
                                (state.recordingFileName?.let { " · $it" } ?: "")
                        } else {
                            "Saves a video to ${saveLocationDisplayName(recSaveLocation)} — no need to go live."
                        },
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    if (recording) {
                        Spacer(Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            StatItem(
                                label = "Duration",
                                value = formatDuration(state.recordingDurationMs),
                                modifier = Modifier.weight(1f)
                            )
                            StatItem(
                                label = "File size",
                                value = formatBytes(state.recordingBytes),
                                modifier = Modifier.weight(1f)
                            )
                            StatItem(
                                label = "Source",
                                value = if (state.source == StreamService.SOURCE_SCREEN) "Screen" else "Camera",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (!recording) {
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
                            selected = recResolution == "720p",
                            onClick = { recResolution = "720p"; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "1080p",
                            selected = recResolution == "1080p",
                            onClick = { recResolution = "1080p"; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "1440p",
                            selected = recResolution == "1440p",
                            onClick = { recResolution = "1440p"; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Native",
                            selected = recResolution == "native",
                            onClick = { recResolution = "native"; persistRecSettings() },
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

            if (!recording) {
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
                            selected = recOrientation == StreamService.REC_ORIENT_AUTO,
                            onClick = { recOrientation = StreamService.REC_ORIENT_AUTO; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Portrait",
                            selected = recOrientation == StreamService.REC_ORIENT_PORTRAIT,
                            onClick = { recOrientation = StreamService.REC_ORIENT_PORTRAIT; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "Landscape",
                            selected = recOrientation == StreamService.REC_ORIENT_LANDSCAPE,
                            onClick = { recOrientation = StreamService.REC_ORIENT_LANDSCAPE; persistRecSettings() },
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

            if (!recording) {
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
                            selected = recFps == 60,
                            onClick = { recFps = 60; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "30 fps",
                            selected = recFps == 30,
                            onClick = { recFps = 30; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!recording) {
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
                            value = recBitrateMbps.toFloat(),
                            onValueChange = { recBitrateMbps = it.toInt() },
                            onValueChangeFinished = { persistRecSettings() },
                            valueRange = 4f..16f,
                            steps = 11,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = AccentRed,
                                activeTrackColor = AccentRed,
                                inactiveTrackColor = Border
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$recBitrateMbps Mbps",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentText,
                            textAlign = TextAlign.End,
                            // 52dp fits the widest value ("16 Mbps", ~48dp)
                            // with just enough slack not to clip; with the
                            // 8dp spacer the gap to the slider is ~12dp at
                            // max, and the slider (weight 1f) gains the
                            // ~24dp this frees.
                            modifier = Modifier.width(52.dp)
                        )
                    }
                }
            }

            if (!recording) {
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
                            selected = recCodec == StreamService.REC_CODEC_H264,
                            onClick = { recCodec = StreamService.REC_CODEC_H264; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                        SourceOption(
                            label = "H.265",
                            selected = recCodec == StreamService.REC_CODEC_H265,
                            onClick = { recCodec = StreamService.REC_CODEC_H265; persistRecSettings() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (recCodec == StreamService.REC_CODEC_H265) "For smaller video sizes." else "For better compatibility.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (!recording) {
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
                            selected = effectiveRecAudioSource == StreamService.AUDIO_INTERNAL_MIC,
                            onClick = {
                                recAudioSource = StreamService.AUDIO_INTERNAL_MIC
                                persistRecSettings()
                            },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            enabled = source == StreamService.SOURCE_SCREEN
                        )
                        SourceOption(
                            label = "Internal only",
                            selected = effectiveRecAudioSource == StreamService.AUDIO_INTERNAL,
                            onClick = {
                                recAudioSource = StreamService.AUDIO_INTERNAL
                                persistRecSettings()
                            },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            enabled = source == StreamService.SOURCE_SCREEN
                        )
                        SourceOption(
                            label = "Mic only",
                            selected = effectiveRecAudioSource == StreamService.AUDIO_MIC,
                            onClick = {
                                recAudioSource = StreamService.AUDIO_MIC
                                persistRecSettings()
                            },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp
                        )
                    }
                    if (source == StreamService.SOURCE_CAMERA) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Internal audio needs screen capture.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (!recording) {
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
                            text = saveLocationDisplayName(recSaveLocation),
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

            if (recording) {
                Button(
                    onClick = onStop,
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
            } else if (!permissionsGranted) {
                Button(
                    onClick = onRequestPermissions,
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
                    onClick = {
                        onRecord(
                            source, recResolution, recFps, recBitrateKbps,
                            recCodec, effectiveRecAudioSource, recSaveLocation, recOrientation
                        )
                    },
                    enabled = !recordStarting,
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
                        text = if (recordStarting) "Starting…" else "Record",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        state.error?.let { error ->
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

        state.recordingSaved?.let { saved ->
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
                modifier = Modifier.clickable { onOpenTerms() }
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
                modifier = Modifier.clickable { onOpenPrivacy() }
            )
        }
    }
}

/// Friendly name for a recording save location. A plain path (the default
/// "Movies/LiveStream") is shown as-is; a picked folder (a Storage Access
/// Framework tree URI like content://.../tree/primary%3AMovies%2FGGStream)
/// shows its path, e.g. "Movies/GGStream".
private fun saveLocationDisplayName(location: String): String {
    if (!location.startsWith("content://")) return location
    return try {
        val treeId = DocumentsContract.getTreeDocumentId(Uri.parse(location))
        val path = treeId.substringAfter(":", "")
        if (path.isEmpty()) location else path
    } catch (_: Exception) {
        location
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}
