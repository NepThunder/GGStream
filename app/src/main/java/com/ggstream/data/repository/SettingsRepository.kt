package com.ggstream.data.repository

import android.content.Context
import com.ggstream.SecurePrefs
import com.ggstream.StreamService
import com.ggstream.YouTubeAuth
import com.ggstream.YouTubeLiveManager

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs by lazy { SecurePrefs.prefs(appContext) }

    fun savedStreamKey(): String = prefs.getString("youtube_key", "") ?: ""

    fun savedStreamOrientation(): String =
        if (prefs.getString("stream_orientation", null) == StreamService.STREAM_ORIENT_VERTICAL)
            StreamService.STREAM_ORIENT_VERTICAL
        else StreamService.STREAM_ORIENT_HORIZONTAL

    fun saveStreamOrientation(orientation: String) {
        prefs.edit().putString("stream_orientation", orientation).apply()
    }

    fun savedQuality(): String =
        prefs.getString("quality", StreamService.QUALITY_720P60) ?: StreamService.QUALITY_720P60

    fun savedBitrateKbps(): Int = prefs.getInt("bitrate_kbps", 0)

    fun savedChatEnabled(): Boolean = prefs.getBoolean("chat_overlay_enabled", true)

    fun savedDiagnosticsEnabled(): Boolean =
        prefs.getBoolean("diagnostics_enabled", true)

    fun savedChatOpacity(): Int = prefs.getInt("chat_opacity", 52)

    fun saveChatOpacity(percent: Int) {
        prefs.edit().putInt("chat_opacity", percent.coerceIn(0, 100)).apply()
    }

    fun savedStreamMode(): String {
        val stored = prefs.getString("stream_mode", null)
        // The old RTMP mode now lives under the YouTube tab, and
        // TikTok is hidden for now — both fall back to YouTube, so a
        // saved TikTok mode can never strand the app on its empty tab.
        if (stored == StreamService.STREAM_MODE_RTMP ||
            stored == StreamService.STREAM_MODE_TIKTOK
        ) return StreamService.STREAM_MODE_YOUTUBE
        return stored ?: StreamService.STREAM_MODE_YOUTUBE
    }

    fun saveStreamMode(mode: String) {
        prefs.edit().putString("stream_mode", mode).apply()
    }

    fun savedConnectMethod(): String {
        val stored = prefs.getString("connect_method", null)
        if (stored != null) return stored
        return when {
            YouTubeLiveManager.getSavedBroadcast(appContext) != null -> StreamService.CONNECT_YOUTUBE
            YouTubeAuth.isSignedIn(appContext) -> StreamService.CONNECT_YOUTUBE
            savedStreamKey().isNotBlank() -> StreamService.CONNECT_RTMP
            else -> StreamService.CONNECT_YOUTUBE
        }
    }

    fun saveConnectMethod(method: String) {
        prefs.edit().putString("connect_method", method).apply()
    }

    fun savedAudioSource(): String {
        val stored = prefs.getString("audio_source", null)
        return if (stored == StreamService.AUDIO_INTERNAL ||
            stored == StreamService.AUDIO_INTERNAL_MIC
        ) {
            stored
        } else {
            StreamService.AUDIO_MIC
        }
    }

    fun saveAudioSource(source: String) {
        prefs.edit().putString("audio_source", source).apply()
    }

    fun savedRecResolution(): String =
        prefs.getString("rec_resolution", "720p") ?: "720p"

    fun savedRecFps(): Int = prefs.getInt("rec_fps", 60)

    fun savedRecBitrateKbps(): Int = prefs.getInt("rec_bitrate_kbps", 8000)

    fun savedRecCodec(): String =
        prefs.getString("rec_codec", StreamService.REC_CODEC_H265) ?: StreamService.REC_CODEC_H265

    fun savedRecAudioSource(): String {
        val stored = prefs.getString("rec_audio_source", null)
        return if (stored == StreamService.AUDIO_INTERNAL ||
            stored == StreamService.AUDIO_INTERNAL_MIC
        ) {
            stored
        } else {
            StreamService.AUDIO_MIC
        }
    }

    fun savedRecSaveLocation(): String =
        prefs.getString("rec_save_location", "Movies/LiveStream") ?: "Movies/LiveStream"

    fun savedRecOrientation(): String =
        prefs.getString("rec_orientation", StreamService.REC_ORIENT_AUTO) ?: StreamService.REC_ORIENT_AUTO

    fun saveRecSettings(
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

    fun saveStreamSettings(key: String, quality: String, bitrateKbps: Int) {
        prefs.edit().putString("youtube_key", key).putString("quality", quality)
            .putInt("bitrate_kbps", bitrateKbps).apply()
    }

    fun saveQualityAndBitrate(quality: String, bitrateKbps: Int) {
        prefs.edit().putString("quality", quality)
            .putInt("bitrate_kbps", bitrateKbps).apply()
    }

    fun saveChatEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("chat_overlay_enabled", enabled).apply()
    }
}
