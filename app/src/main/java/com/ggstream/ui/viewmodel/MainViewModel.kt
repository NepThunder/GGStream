package com.ggstream.ui.viewmodel

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ggstream.ChatManager
import com.ggstream.GGTheme
import com.ggstream.SavedBroadcast
import com.ggstream.StreamService
import com.ggstream.data.repository.SettingsRepository
import com.ggstream.data.repository.StreamRepository
import com.ggstream.data.repository.YouTubeRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val permissionsGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val ytSignedIn: Boolean = false,
    val ytChannel: ChatManager.ChannelInfo? = null,
    val overlayGranted: Boolean = false,
    val chatEnabled: Boolean = true,
    val chatOpacity: Int = 52,
    val diagnosticsEnabled: Boolean = true,
    val chatError: String? = null,
    val streamMode: String = StreamService.STREAM_MODE_YOUTUBE,
    val connectMethod: String = StreamService.CONNECT_YOUTUBE,
    val audioSource: String = StreamService.AUDIO_MIC,
    val savedBroadcast: SavedBroadcast? = null,
    val showLivestreamSetup: Boolean = false,
    val goLiveError: String? = null,
    val goLiveStarting: Boolean = false,
    val recordStarting: Boolean = false
)

sealed interface MainEvent {
    data object RequestScreenCapture : MainEvent
    data class RequestPermissions(val permissions: List<String>) : MainEvent
    data class LaunchWebAuth(val uri: Uri) : MainEvent
    data class OpenLegalPage(val path: String) : MainEvent
    data object OpenOverlaySettings : MainEvent
    data object OpenBatterySettings : MainEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsRepository(application)
    private val youTube = YouTubeRepository(application)
    private val stream = StreamRepository(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MainEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<MainEvent> = _events.asSharedFlow()

    // MediaProjection consent round-trip. These are plain fields, not
    // state — the UI never observes them; they only carry the go-live /
    // record parameters from the button tap to the consent result.
    var pendingAction = "stream"
    var pendingYoutubeUrl = ""
    var pendingYoutubeKey = ""
    var pendingAudioSource = StreamService.AUDIO_MIC
    var pendingQuality = StreamService.QUALITY_720P60
    var pendingStreamOrientation = StreamService.STREAM_ORIENT_HORIZONTAL
    var pendingBitrateKbps = 8000
    var pendingRecResolution = "720p"
    var pendingRecFps = 60
    var pendingRecBitrateKbps = 8000
    var pendingRecCodec = StreamService.REC_CODEC_H265
    var pendingRecAudioSource = StreamService.AUDIO_MIC
    var pendingRecSaveLocation = "Movies/LiveStream"
    var pendingRecOrientation = StreamService.REC_ORIENT_AUTO

    init {
        viewModelScope.launch {
            youTube.channel.collect { channel ->
                _uiState.update { it.copy(ytChannel = channel) }
            }
        }
    }

    fun initialize(launchIntent: Intent?) {
        GGTheme.load(getApplication())
        checkPermissions()
        requestPermissionsIfNeeded()
        refreshChatState()
        _uiState.update {
            it.copy(
                streamMode = settings.savedStreamMode(),
                connectMethod = settings.savedConnectMethod(),
                audioSource = settings.savedAudioSource(),
                chatOpacity = settings.savedChatOpacity(),
                diagnosticsEnabled = settings.savedDiagnosticsEnabled(),
                savedBroadcast = youTube.getSavedBroadcast()
            )
        }
        ChatManager.setChatOpacity(settings.savedChatOpacity())
        handleOAuthRedirect(launchIntent)
        if (youTube.isSignedIn() && youTube.channel.value == null) {
            verifyChatAccess()
        }
    }

    fun onResume() {
        stream.setUiForeground(true)
        checkPermissions()
        checkBatteryUnrestricted()
        refreshChatState()
        checkSavedBroadcastFinished()
    }

    fun onPause() {
        stream.setUiForeground(false)
    }

    fun checkPermissions() {
        val app = getApplication<Application>()
        val granted =
            ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        _uiState.update { it.copy(permissionsGranted = granted) }
    }

    fun requestPermissionsIfNeeded() {
        val app = getApplication<Application>()
        val needed = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(app, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            _events.tryEmit(MainEvent.RequestPermissions(missing))
        }
    }

    fun checkBatteryUnrestricted() {
        val app = getApplication<Application>()
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val unrestricted = powerManager?.isIgnoringBatteryOptimizations(app.packageName) ?: true
        _uiState.update { it.copy(batteryUnrestricted = unrestricted) }
    }

    fun requestBatteryUnrestricted() {
        _events.tryEmit(MainEvent.OpenBatterySettings)
    }

    fun refreshChatState() {
        _uiState.update {
            it.copy(
                ytSignedIn = youTube.isSignedIn(),
                overlayGranted = Settings.canDrawOverlays(getApplication()),
                chatEnabled = settings.savedChatEnabled()
            )
        }
    }

    fun verifyChatAccess() {
        viewModelScope.launch {
            _uiState.update { it.copy(chatError = "Checking YouTube access…") }
            _uiState.update { it.copy(chatError = youTube.verifyAccess()) }
            refreshChatState()
        }
    }

    fun checkSavedBroadcastFinished() {
        val broadcast = _uiState.value.savedBroadcast ?: return
        if (!youTube.isSignedIn()) return
        viewModelScope.launch {
            val finished = youTube.isBroadcastFinished(broadcast.id)
            if (finished == true && _uiState.value.savedBroadcast?.id == broadcast.id) {
                Log.i("MainViewModel", "Saved livestream ${broadcast.id} (${broadcast.title}) is finished — clearing")
                youTube.clearBroadcast()
                _uiState.update { it.copy(savedBroadcast = null) }
            }
        }
    }

    fun cycleTheme() {
        val next = GGTheme.cycle(getApplication())
        Toast.makeText(getApplication(), "Theme: ${next.displayName}", Toast.LENGTH_SHORT).show()
    }

    fun openLegalPage(path: String) {
        _events.tryEmit(MainEvent.OpenLegalPage(path))
    }

    fun openOverlaySettings() {
        _events.tryEmit(MainEvent.OpenOverlaySettings)
    }

    fun launchWebAuth() {
        _uiState.update { it.copy(chatError = null, ytChannel = null) }
        youTube.clearChannel()
        val verifier = youTube.generateCodeVerifier()
        val state = youTube.generateState()
        youTube.saveAuthRequest(verifier, state)
        val uri = youTube.buildAuthUri(youTube.codeChallenge(verifier), state)
        Log.d("YouTubeAuth", "Launching web sign-in")
        _events.tryEmit(MainEvent.LaunchWebAuth(uri))
    }

    fun disconnectYouTube() {
        // S5: revoke server-side, then drop the in-memory
        // token and stop the chat poll loop.
        viewModelScope.launch {
            youTube.revokeAndSignOut()
            youTube.stopChat()
            youTube.clearChannel()
            _uiState.update { it.copy(chatError = null, ytChannel = null) }
            refreshChatState()
        }
    }

    fun handleOAuthRedirect(intent: Intent?) {
        val data = intent?.data ?: return
        // S7: only accept the https App Link redirect, delivered as a VIEW intent.
        if (data.scheme != "https") return
        if (intent?.action != Intent.ACTION_VIEW) return
        if (data.host != "ggstream.netlify.app" || data.path != "/oauth2callback") return
        val error = data.getQueryParameter("error")
        if (error != null) {
            Log.e("YouTubeAuth", "OAuth redirect error: $error")
            _uiState.update { it.copy(chatError = "YouTube sign-in failed: $error") }
            return
        }
        val code = data.getQueryParameter("code") ?: return
        val (verifier, savedState) = youTube.peekAuthRequest()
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
        if (youTube.lastHandledCode() == code) {
            Log.d("YouTubeAuth", "OAuth code already handled — ignoring duplicate redirect")
            return
        }
        youTube.markCodeHandled(code)
        youTube.clearAuthRequest()
        Log.d("YouTubeAuth", "OAuth code received, exchanging for tokens")
        viewModelScope.launch {
            _uiState.update { it.copy(chatError = "Checking YouTube access…") }
            if (youTube.exchangeCode(code, verifier)) {
                _uiState.update { it.copy(chatError = youTube.verifyAccess()) }
            } else {
                // S12: clear the handled mark so a retry can reuse the code.
                youTube.clearLastHandledCode()
                _uiState.update { it.copy(chatError = "YouTube sign-in failed. Please try again.") }
            }
            refreshChatState()
        }
    }

    fun setStreamMode(mode: String) {
        _uiState.update { it.copy(streamMode = mode, goLiveError = null) }
        settings.saveStreamMode(mode)
    }

    fun setConnectMethod(method: String) {
        _uiState.update { it.copy(connectMethod = method) }
        settings.saveConnectMethod(method)
    }

    fun setAudioSource(source: String) {
        _uiState.update { it.copy(audioSource = source) }
        settings.saveAudioSource(source)
    }

    fun setChatEnabled(enabled: Boolean) {
        _uiState.update { it.copy(chatEnabled = enabled) }
        settings.saveChatEnabled(enabled)
        stream.setChatEnabled(enabled)
    }

    fun setDiagnosticsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(diagnosticsEnabled = enabled) }
        com.ggstream.Diagnostics.setEnabled(getApplication(), enabled)
    }

    fun setChatOpacity(percent: Int) {
        val value = percent.coerceIn(0, 100)
        _uiState.update { it.copy(chatOpacity = value) }
        settings.saveChatOpacity(value)
        ChatManager.setChatOpacity(value)
    }

    fun setShowLivestreamSetup(show: Boolean) {
        _uiState.update { it.copy(showLivestreamSetup = show) }
    }

    fun onBroadcastSaved(broadcast: SavedBroadcast) {
        _uiState.update { it.copy(savedBroadcast = broadcast, showLivestreamSetup = false) }
    }

    fun onBroadcastDeleted(id: String) {
        if (_uiState.value.savedBroadcast?.id == id) {
            youTube.clearBroadcast()
            _uiState.update { it.copy(savedBroadcast = null) }
        }
    }

    fun stopStream() {
        stream.stop()
    }

    fun startGoLive(
        youtubeUrl: String,
        youtubeKey: String,
        source: String,
        quality: String,
        orientation: String,
        bitrateKbps: Int,
        audioSource: String
    ) {
        if (_uiState.value.goLiveStarting) return
        _uiState.update { it.copy(goLiveError = null, goLiveStarting = true) }
        settings.saveStreamSettings(youtubeKey, quality, bitrateKbps)
        beginGoLive(youtubeUrl, youtubeKey, source, quality, orientation, bitrateKbps, audioSource)
    }

    fun goLiveYouTube(
        source: String,
        quality: String,
        orientation: String,
        bitrateKbps: Int,
        audioSource: String
    ) {
        if (_uiState.value.goLiveStarting) return
        if (!youTube.isSignedIn()) {
            _uiState.update { it.copy(goLiveError = "Connect YouTube first, or pick RTMP below and enter a stream key.") }
            return
        }
        val broadcast = _uiState.value.savedBroadcast ?: youTube.getSavedBroadcast()
        if (broadcast == null) {
            _uiState.update { it.copy(goLiveError = "Set up your livestream first: add a title, description and thumbnail.") }
            return
        }
        _uiState.update { it.copy(goLiveError = null, goLiveStarting = true, savedBroadcast = broadcast) }
        beginGoLive(
            youtubeUrl = broadcast.rtmpUrl,
            youtubeKey = broadcast.streamKey,
            source = source,
            quality = quality,
            orientation = orientation,
            bitrateKbps = bitrateKbps,
            audioSource = audioSource
        )
    }

    fun beginGoLive(
        youtubeUrl: String,
        youtubeKey: String,
        source: String,
        quality: String,
        orientation: String,
        bitrateKbps: Int,
        audioSource: String
    ) {
        // S1: never start a stream over cleartext RTMP for a YouTube host.
        val secureUrl = youTube.toRtmps(youtubeUrl)
        pendingAction = "stream"
        if (source == StreamService.SOURCE_SCREEN) {
            pendingYoutubeUrl = secureUrl
            pendingYoutubeKey = youtubeKey
            pendingQuality = quality
            pendingStreamOrientation = orientation
            pendingBitrateKbps = bitrateKbps
            pendingAudioSource = audioSource
            _events.tryEmit(MainEvent.RequestScreenCapture)
        } else {
            stream.startStream(
                youtubeUrl = secureUrl,
                youtubeKey = youtubeKey,
                source = StreamService.SOURCE_CAMERA,
                quality = quality,
                orientation = orientation,
                bitrateKbps = bitrateKbps,
                audioSource = audioSource
            )
            _uiState.update { it.copy(goLiveStarting = false) }
        }
    }

    fun beginRecording(
        source: String,
        resolution: String,
        fps: Int,
        bitrateKbps: Int,
        codec: String,
        audioSource: String,
        saveLocation: String,
        orientation: String = StreamService.REC_ORIENT_AUTO
    ) {
        if (_uiState.value.recordStarting) return
        _uiState.update { it.copy(recordStarting = true) }
        pendingAction = "record"
        if (source == StreamService.SOURCE_SCREEN) {
            pendingRecResolution = resolution
            pendingRecFps = fps
            pendingRecBitrateKbps = bitrateKbps
            pendingRecCodec = codec
            pendingRecAudioSource = audioSource
            pendingRecSaveLocation = saveLocation
            pendingRecOrientation = orientation
            _events.tryEmit(MainEvent.RequestScreenCapture)
        } else {
            stream.startRecord(
                source = StreamService.SOURCE_CAMERA,
                resolution = resolution,
                fps = fps,
                bitrateKbps = bitrateKbps,
                codec = codec,
                audioSource = audioSource,
                saveLocation = saveLocation,
                orientation = orientation
            )
            _uiState.update { it.copy(recordStarting = false) }
        }
    }

    fun onScreenCaptureResult(resultCode: Int, resultData: Intent?) {
        _uiState.update { it.copy(goLiveStarting = false, recordStarting = false) }
        if (resultCode == Activity.RESULT_OK && resultData != null) {
            if (pendingAction == "record") {
                stream.startRecord(
                    source = StreamService.SOURCE_SCREEN,
                    resolution = pendingRecResolution,
                    fps = pendingRecFps,
                    bitrateKbps = pendingRecBitrateKbps,
                    codec = pendingRecCodec,
                    audioSource = pendingRecAudioSource,
                    saveLocation = pendingRecSaveLocation,
                    orientation = pendingRecOrientation,
                    resultCode = resultCode,
                    resultData = resultData
                )
            } else {
                stream.startStream(
                    youtubeUrl = pendingYoutubeUrl,
                    youtubeKey = pendingYoutubeKey,
                    source = StreamService.SOURCE_SCREEN,
                    quality = pendingQuality,
                    orientation = pendingStreamOrientation,
                    bitrateKbps = pendingBitrateKbps,
                    audioSource = pendingAudioSource,
                    resultCode = resultCode,
                    resultData = resultData
                )
            }
        } else {
            val retryHint = if (pendingAction == "record") "Tap Record to try again." else "Tap Go live to try again."
            stream.updateState {
                it.copy(
                    isStreaming = false,
                    isRecording = false,
                    error = "Screen capture permission was denied. $retryHint"
                )
            }
        }
    }
}
