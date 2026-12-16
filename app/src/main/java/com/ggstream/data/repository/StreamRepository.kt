package com.ggstream.data.repository

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ggstream.LiveStats
import com.ggstream.StreamService
import com.ggstream.StreamUiState
import kotlinx.coroutines.flow.StateFlow

class StreamRepository(context: Context) {
    private val appContext = context.applicationContext

    val state: StateFlow<StreamUiState> = StreamService.state
    val liveStats: StateFlow<LiveStats> = StreamService.liveStats

    fun updateState(transform: (StreamUiState) -> StreamUiState) =
        StreamService.updateState(transform)

    fun setUiForeground(foreground: Boolean) {
        StreamService.uiForeground = foreground
    }

    fun startStream(
        youtubeUrl: String,
        youtubeKey: String,
        source: String,
        quality: String = StreamService.QUALITY_720P60,
        orientation: String = StreamService.STREAM_ORIENT_HORIZONTAL,
        bitrateKbps: Int = 0,
        audioSource: String = StreamService.AUDIO_MIC,
        resultCode: Int = 0,
        resultData: Intent? = null
    ) {
        val intent = Intent(appContext, StreamService::class.java).apply {
            action = StreamService.ACTION_START
            putExtra(StreamService.EXTRA_YOUTUBE_URL, youtubeUrl)
            putExtra(StreamService.EXTRA_YOUTUBE_KEY, youtubeKey)
            putExtra(StreamService.EXTRA_SOURCE, source)
            putExtra(StreamService.EXTRA_QUALITY, quality)
            putExtra(StreamService.EXTRA_STREAM_ORIENTATION, orientation)
            putExtra(StreamService.EXTRA_BITRATE, bitrateKbps)
            putExtra(StreamService.EXTRA_AUDIO_SOURCE, audioSource)
            if (source == StreamService.SOURCE_SCREEN) {
                putExtra(StreamService.EXTRA_RESULT_CODE, resultCode)
                putExtra(StreamService.EXTRA_RESULT_DATA, resultData)
            }
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun startRecord(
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
        val intent = Intent(appContext, StreamService::class.java).apply {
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
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun stop() {
        val intent = Intent(appContext, StreamService::class.java).apply {
            action = StreamService.ACTION_STOP
        }
        appContext.startService(intent)
    }

    fun setChatEnabled(enabled: Boolean) {
        val intent = Intent(appContext, StreamService::class.java).apply {
            action = StreamService.ACTION_SET_CHAT_ENABLED
            putExtra(StreamService.EXTRA_CHAT_ENABLED, enabled)
        }
        appContext.startService(intent)
    }
}
