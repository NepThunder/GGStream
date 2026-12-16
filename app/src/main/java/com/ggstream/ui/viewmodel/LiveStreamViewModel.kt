package com.ggstream.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ggstream.LiveStats
import com.ggstream.StreamService
import com.ggstream.StreamUiState
import com.ggstream.data.repository.SettingsRepository
import com.ggstream.data.repository.StreamRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LiveStreamUiState(
    val youtubeUrl: String = "rtmps://a.rtmps.youtube.com/live2",
    val youtubeKey: String = "",
    val source: String = StreamService.SOURCE_SCREEN,
    val audioSource: String = StreamService.AUDIO_MIC,
    val quality: String = StreamService.QUALITY_720P60,
    val streamOrientation: String = StreamService.STREAM_ORIENT_HORIZONTAL,
    val bitrateText: String = "8000",
    val enteredBitrateKbps: Int = 8000,
    val minBitrateKbps: Int = 2000,
    val maxBitrateKbps: Int = 10000,
    val bitrateKbps: Int = 8000,
    val bitrateTooLowFor1080p: Boolean = false,
    val bitrateTooHighFor1080p: Boolean = false,
    val bitrateTooHighFor720p: Boolean = false,
    val effectiveAudioSource: String = StreamService.AUDIO_MIC,
    val mainTab: String = "live",
    val recResolution: String = "720p",
    val recFps: Int = 60,
    val recBitrateMbps: Int = 8,
    val recCodec: String = StreamService.REC_CODEC_H265,
    val recAudioSource: String = StreamService.AUDIO_MIC,
    val recSaveLocation: String = "Movies/LiveStream",
    val recOrientation: String = StreamService.REC_ORIENT_AUTO,
    val recBitrateKbps: Int = 8000,
    val recResolutionLabel: String = "1280×720",
    val effectiveRecAudioSource: String = StreamService.AUDIO_MIC
)

private fun LiveStreamUiState.withDerived(): LiveStreamUiState {
    val entered = bitrateText.toIntOrNull() ?: 0
    // 1080p30 is 6..14 Mbps, 720p60 is 2..10 Mbps.
    val min = if (quality == StreamService.QUALITY_1080P30) 6000 else 2000
    val max = if (quality == StreamService.QUALITY_1080P30) 14000 else 10000
    val kbps = entered.coerceIn(min, max)
    val effAudio = if (source == StreamService.SOURCE_CAMERA) {
        StreamService.AUDIO_MIC
    } else {
        audioSource
    }
    val recKbps = (recBitrateMbps * 1000).coerceIn(4000, 16000)
    val recLabel = run {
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
    val effRecAudio = if (source == StreamService.SOURCE_CAMERA) {
        StreamService.AUDIO_MIC
    } else {
        recAudioSource
    }
    return copy(
        enteredBitrateKbps = entered,
        minBitrateKbps = min,
        maxBitrateKbps = max,
        bitrateKbps = kbps,
        // 1080p30 cannot go live below 6 Mbps or above 14 Mbps, and
        // 720p60 cannot go live above 10 Mbps. An empty field is unset,
        // so only an entered value outside the quality's range blocks
        // Go live.
        bitrateTooLowFor1080p =
            quality == StreamService.QUALITY_1080P30 && entered in 1..5999,
        bitrateTooHighFor1080p =
            quality == StreamService.QUALITY_1080P30 && entered > 14000,
        bitrateTooHighFor720p =
            quality == StreamService.QUALITY_720P60 && entered > 10000,
        effectiveAudioSource = effAudio,
        recBitrateKbps = recKbps,
        recResolutionLabel = recLabel,
        effectiveRecAudioSource = effRecAudio
    )
}

private fun defaultKbps(quality: String): String =
    if (quality == StreamService.QUALITY_1080P30) "14000" else "8000"

class LiveStreamViewModel(
    application: Application,
    private val mainViewModel: MainViewModel
) : AndroidViewModel(application) {
    private val settings = SettingsRepository(application)
    private val stream = StreamRepository(application)

    val streamState: StateFlow<StreamUiState> = stream.state
    val liveStats: StateFlow<LiveStats> = stream.liveStats

    private val _uiState = MutableStateFlow(LiveStreamUiState())
    val uiState: StateFlow<LiveStreamUiState> = _uiState.asStateFlow()

    init {
        val initialQuality = settings.savedQuality()
        val initialBitrateKbps = settings.savedBitrateKbps()
        val initialBitrateText = if (initialBitrateKbps in 2000..20000) {
            // 1080p30 is 6000..14000 Kbps, 720p60 is 2000..10000
            // Kbps; a saved value outside its range is reset to
            // that quality's default.
            val minKbps = if (initialQuality == StreamService.QUALITY_1080P30) 6000 else 2000
            val maxKbps = if (initialQuality == StreamService.QUALITY_1080P30) 14000 else 10000
            if (initialBitrateKbps !in minKbps..maxKbps) defaultKbps(initialQuality)
            else initialBitrateKbps.toString()
        } else defaultKbps(initialQuality)
        _uiState.value = LiveStreamUiState(
            youtubeKey = settings.savedStreamKey(),
            audioSource = settings.savedAudioSource(),
            quality = initialQuality,
            streamOrientation = settings.savedStreamOrientation(),
            bitrateText = initialBitrateText,
            recResolution = settings.savedRecResolution(),
            recFps = settings.savedRecFps(),
            recBitrateMbps = settings.savedRecBitrateKbps() / 1000,
            recCodec = settings.savedRecCodec(),
            recAudioSource = settings.savedRecAudioSource(),
            recSaveLocation = settings.savedRecSaveLocation(),
            recOrientation = settings.savedRecOrientation()
        ).withDerived()
    }

    fun setYoutubeUrl(url: String) {
        _uiState.update { it.copy(youtubeUrl = url).withDerived() }
    }

    fun setYoutubeKey(key: String) {
        _uiState.update { it.copy(youtubeKey = key).withDerived() }
    }

    fun setSource(source: String) {
        _uiState.update { it.copy(source = source).withDerived() }
    }

    fun setAudioSource(source: String) {
        _uiState.update { it.copy(audioSource = source).withDerived() }
        mainViewModel.setAudioSource(source)
    }

    fun setQuality(quality: String) {
        _uiState.update { current ->
            if (quality == current.quality) return@update current
            val newBitrateText = if (quality == StreamService.QUALITY_720P60) {
                if (current.enteredBitrateKbps !in 2000..10000) "8000" else current.bitrateText
            } else {
                if (current.enteredBitrateKbps !in 6000..14000) "14000" else current.bitrateText
            }
            current.copy(quality = quality, bitrateText = newBitrateText).withDerived()
        }
    }

    fun setStreamOrientation(orientation: String) {
        _uiState.update { it.copy(streamOrientation = orientation) }
        settings.saveStreamOrientation(orientation)
    }

    fun setBitrateText(text: String) {
        val digits = text.filter { c -> c.isDigit() }.take(5)
        _uiState.update { it.copy(bitrateText = digits).withDerived() }
    }

    fun persistQualityAndBitrate(quality: String, bitrateKbps: Int) {
        settings.saveQualityAndBitrate(quality, bitrateKbps)
    }

    fun setMainTab(tab: String) {
        _uiState.update { it.copy(mainTab = tab) }
    }

    fun setRecResolution(resolution: String) {
        _uiState.update { it.copy(recResolution = resolution).withDerived() }
        persistRecSettings()
    }

    fun setRecOrientation(orientation: String) {
        _uiState.update { it.copy(recOrientation = orientation).withDerived() }
        persistRecSettings()
    }

    fun setRecFps(fps: Int) {
        _uiState.update { it.copy(recFps = fps).withDerived() }
        persistRecSettings()
    }

    fun setRecBitrateMbps(value: Float) {
        _uiState.update { it.copy(recBitrateMbps = value.toInt()).withDerived() }
    }

    fun setRecCodec(codec: String) {
        _uiState.update { it.copy(recCodec = codec).withDerived() }
        persistRecSettings()
    }

    fun setRecAudioSource(source: String) {
        _uiState.update { it.copy(recAudioSource = source).withDerived() }
        persistRecSettings()
    }

    fun setRecSaveLocation(location: String) {
        _uiState.update { it.copy(recSaveLocation = location).withDerived() }
        persistRecSettings()
    }

    fun persistRecSettings() {
        val s = _uiState.value
        settings.saveRecSettings(
            s.recResolution, s.recFps, s.recBitrateKbps, s.recCodec,
            s.recAudioSource, s.recSaveLocation, s.recOrientation
        )
    }

    fun goLive() {
        val s = _uiState.value
        mainViewModel.startGoLive(
            s.youtubeUrl, s.youtubeKey, s.source, s.quality, s.streamOrientation,
            s.bitrateKbps, s.effectiveAudioSource
        )
    }

    fun goLiveYouTube() {
        val s = _uiState.value
        mainViewModel.goLiveYouTube(
            s.source, s.quality, s.streamOrientation, s.bitrateKbps, s.effectiveAudioSource
        )
    }

    fun record() {
        val s = _uiState.value
        mainViewModel.beginRecording(
            s.source, s.recResolution, s.recFps, s.recBitrateKbps,
            s.recCodec, s.effectiveRecAudioSource, s.recSaveLocation, s.recOrientation
        )
    }

    fun stop() {
        mainViewModel.stopStream()
    }
}

class LiveStreamViewModelFactory(
    private val application: Application,
    private val mainViewModel: MainViewModel
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LiveStreamViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LiveStreamViewModel(application, mainViewModel) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
