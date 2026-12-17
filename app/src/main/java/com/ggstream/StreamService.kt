package com.ggstream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.stream_core.RecordingStats
import uniffi.stream_core.StreamConfig
import uniffi.stream_core.StreamException
import uniffi.stream_core.StreamTarget
import uniffi.stream_core.VideoCodec
import uniffi.stream_core.ConnectionState
import uniffi.stream_core.DualStreamStats
import uniffi.stream_core.consumeKeyframeRequest
import uniffi.stream_core.getRecordingStats
import uniffi.stream_core.getStreamStats
import uniffi.stream_core.pushEncodedAudioPacket
import uniffi.stream_core.pushEncodedVideoPacket
import uniffi.stream_core.setAudioSequenceHeader
import uniffi.stream_core.setHevcSequenceHeader
import uniffi.stream_core.setVideoSequenceHeader
import uniffi.stream_core.startDualStream
import uniffi.stream_core.startRecording
import uniffi.stream_core.stopDualStream
import uniffi.stream_core.stopRecording
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class StreamUiState(
    val isStreaming: Boolean = false,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingStartedAtMs: Long = 0,
    val recordingFileName: String? = null,
    val recordingBytes: Long = 0,
    val recordingDurationMs: Long = 0,
    val recordingSaved: String? = null,
    val error: String? = null,
    val source: String = StreamService.SOURCE_SCREEN,
    val quality: String = StreamService.QUALITY_720P60,
    val orientation: String = StreamService.STREAM_ORIENT_HORIZONTAL
)

// Live-stream counters, kept on their own StateFlow so the 2 s stats
// refresh recomposes only the stats rows, not the whole Live tab. The
// main StreamUiState changes only on real state transitions (start/stop,
// source, quality), so the rest of the screen stays untouched while live.
data class LiveStats(
    val youtubeState: String = "Idle",
    val youtubeBytes: Long = 0,
    val audioFrames: Long = 0,
    val youtubeVideoFrames: Long = 0,
    val youtubeDropped: Long = 0,
    val youtubeReconnects: Long = 0,
    val youtubeLastError: String = "",
    val youtubeBitrateKbps: Int = 0
)

class StreamService : Service() {
    companion object {
        const val ACTION_START = "com.ggstream.ACTION_START"
        const val ACTION_RECORD = "com.ggstream.ACTION_RECORD"
        const val ACTION_STOP = "com.ggstream.ACTION_STOP"
        const val ACTION_PAUSE_RECORDING = "com.ggstream.ACTION_PAUSE_RECORDING"
        const val ACTION_RESUME_RECORDING = "com.ggstream.ACTION_RESUME_RECORDING"
        const val ACTION_SHOW_CHAT = "com.ggstream.ACTION_SHOW_CHAT"
        const val ACTION_HIDE_CHAT = "com.ggstream.ACTION_HIDE_CHAT"
        const val ACTION_SET_CHAT_ENABLED = "com.ggstream.ACTION_SET_CHAT_ENABLED"
        const val EXTRA_CHAT_ENABLED = "chat_enabled"
        const val EXTRA_YOUTUBE_URL = "youtube_url"
        const val EXTRA_YOUTUBE_KEY = "youtube_key"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_BITRATE = "bitrate_kbps"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val SOURCE_SCREEN = "screen"
        const val SOURCE_CAMERA = "camera"
        const val QUALITY_720P60 = "720p60"
        const val QUALITY_1080P30 = "1080p30"
        const val STREAM_MODE_YOUTUBE = "youtube"
        const val STREAM_MODE_RTMP = "rtmp"
        const val STREAM_MODE_TIKTOK = "tiktok"
        const val CONNECT_YOUTUBE = "youtube"
        const val CONNECT_RTMP = "rtmp"
        const val EXTRA_AUDIO_SOURCE = "audio_source"
        const val EXTRA_REC_RESOLUTION = "rec_resolution"
        const val EXTRA_REC_FPS = "rec_fps"
        const val EXTRA_REC_BITRATE = "rec_bitrate_kbps"
        const val EXTRA_REC_CODEC = "rec_codec"
        const val EXTRA_REC_SAVE_LOCATION = "rec_save_location"
        const val EXTRA_REC_ORIENTATION = "rec_orientation"
        const val EXTRA_STREAM_ORIENTATION = "stream_orientation"
        const val STREAM_ORIENT_HORIZONTAL = "horizontal"
        const val STREAM_ORIENT_VERTICAL = "vertical"
        const val REC_ORIENT_AUTO = "auto"
        const val REC_ORIENT_PORTRAIT = "portrait"
        const val REC_ORIENT_LANDSCAPE = "landscape"
        const val REC_CODEC_H264 = "h264"
        const val REC_CODEC_H265 = "h265"
        const val REC_RES_720P = "720p"
        const val REC_RES_1080P = "1080p"
        const val REC_RES_1440P = "1440p"
        const val REC_RES_NATIVE = "native"
        // Adaptive recording (suspend/probe) — recording-only CPU saver.
        // When true, a static screen suspends the video encoder and detaches
        // the VirtualDisplay surface until a periodic probe detects motion.
        // Audio is never suspended and live streaming is never affected.
        // Set to false to restore the previous always-on recording behaviour.
        const val ENABLE_ADAPTIVE_RECORDING = true
        // No non-keyframe for this long means the picture is static.
        // Keyframes do not count: they arrive every I-frame interval (2 s)
        // regardless of content, so they must not reset this timer.
        const val ADAPTIVE_STATIC_MS = 750L
        const val ADAPTIVE_PROBE_INTERVAL_MS = 2000L
        const val ADAPTIVE_PROBE_MS = 300L
        // Buffered frames may still arrive briefly after suspending; only a
        // frame after this grace period proves the encoder ignored suspend.
        const val ADAPTIVE_SUSPEND_GRACE_MS = 500L
        const val AUDIO_MIC = "mic"
        const val AUDIO_INTERNAL = "internal"
        const val AUDIO_INTERNAL_MIC = "internal_mic"

        private data class Quality(val width: Int, val height: Int, val fps: Int, val bitrateKbps: Int, val label: String)

        private fun qualityFor(name: String, vertical: Boolean = false): Quality {
            val base = when (name) {
                QUALITY_1080P30 -> Quality(1920, 1080, 30, 14000, "1920×1080 @ 30fps")
                else -> Quality(1280, 720, 60, 8000, "1280×720 @ 60fps")
            }
            // Vertical swaps the frame to 9:16 for Shorts-style
            // streams. Same pixel count, so bitrate ranges hold.
            return if (vertical) {
                base.copy(
                    width = base.height, height = base.width,
                    label = "${base.height}×${base.width} @ ${base.fps}fps"
                )
            } else base
        }

        private const val CHANNEL_ID = "live_stream"
        private const val NOTIFICATION_ID = 1
        private const val MIN_FREE_SPACE_BYTES = 500L * 1024 * 1024

        private val _state = MutableStateFlow(StreamUiState())
        val state: StateFlow<StreamUiState> = _state.asStateFlow()

        fun updateState(transform: (StreamUiState) -> StreamUiState) {
            _state.value = transform(_state.value)
        }

        private val _liveStats = MutableStateFlow(LiveStats())
        val liveStats: StateFlow<LiveStats> = _liveStats.asStateFlow()

        fun updateLiveStats(transform: (LiveStats) -> LiveStats) {
            _liveStats.value = transform(_liveStats.value)
        }

        // Set by MainActivity onResume/onPause. When false, the stats job
        // still logs the DIAG line but skips the liveStats StateFlow update,
        // so Compose does not recompose the stats rows while the UI is in
        // the background and nobody can see them. The main thread stayed
        // at ~14% with the UI in the background because the every-2 s
        // recomposition kept running; this is what idles it.
        @Volatile var uiForeground: Boolean = false
    }

    private val scopeJob = Job()
    private val scope = CoroutineScope(Dispatchers.IO + scopeJob)
    private val running = AtomicBoolean(false)
    private var youtubeEncoder: VideoEncoder? = null

    // Adaptive stream bitrate. The user's bitrate setting is the
    // ceiling; the controller lowers the encoder's CBR target when
    // the send queue backs up (uplink slower than the encoder) and
    // raises it back slowly when the queue stays near empty.
    private var adaptCeilingKbps = 0
    private var adaptCurrentKbps = 0
    private var adaptLastBytes = 0L
    private var adaptLastDropped = 0L
    private var adaptLastTickMs = 0L
    private var adaptCooldownTicks = 0
    private var adaptCutCooldownTicks = 0
    private var adaptLastQueue = 0
    private var adaptSendRateEwmaKbps = 0
    private var adaptStartedAtMs = 0L
    // Congestion memory: bitrate level that recently congested.
    // Climbing stops here and probes upward slowly instead of
    // jumping straight back to the ceiling that just failed.
    private var adaptLearnedCapKbps = 0
    private var adaptLearnedCapAtMs = 0L
    private var audioEncoder: AudioEncoder? = null
    private var camera: CameraCapture? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var source: String = SOURCE_SCREEN
    private var audioSource: String = AUDIO_MIC
    private var audioRecord: AudioRecord? = null
    private var internalAudioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    @Volatile
    private var audioRunning = false
    @Volatile
    private var videoPtsBaseUs: Long = -1L
    @Volatile
    private var audioPtsBaseUs: Long = -1L
    private var statsJob: Job? = null
    private var keyframeJob: Job? = null
    private var recordingStatsJob: Job? = null
    private var recording = false
    private var recordingUri: Uri? = null
    private var recordingPfd: ParcelFileDescriptor? = null
    private var recordingFileName: String? = null
    private var recordingStartedAtMs: Long = 0
    // User pause (notification Pause/Resume). While paused, video and
    // audio packets are dropped in onOutput and the paused time is
    // subtracted from every later packet's relMs, so the MP4 timeline
    // is continuous — the paused time is skipped, not recorded.
    // recordingPausedTotalMs is the sum of completed pauses; the
    // in-progress pause is measured from recordingPauseStartedAtMs.
    @Volatile
    private var recordingPaused = false
    private var recordingPauseStartedAtMs: Long = 0
    private var recordingPausedTotalMs: Long = 0
    private var recordingStartWallMs: Long = 0
    private enum class AdaptiveState { ACTIVE, SUSPENDED, PROBING }
    // Cross-thread state: the adaptive job runs on Dispatchers.IO and the
    // MediaCodec output callbacks run on the codec callback thread. These
    // fields are @Volatile so each side promptly observes the other's
    // writes. Volatile does not make multi-field transitions atomic; the
    // state machine tolerates that because it re-checks every 100 ms and
    // each transition is idempotent, so a torn read only delays a
    // transition by one poll cycle and cannot corrupt the recording.
    @Volatile
    private var adaptiveState = AdaptiveState.ACTIVE
    @Volatile
    private var adaptiveSuspendVerified: Boolean? = null
    @Volatile
    private var adaptiveSuspendedAtMs: Long = 0L
    @Volatile
    private var adaptiveNextProbeAtMs: Long = 0L
    @Volatile
    private var adaptiveProbeDeadlineMs: Long = 0L
    @Volatile
    private var adaptiveProbeBaselineMs: Long = 0L
    @Volatile
    private var lastNonKeyframeAtMs: Long = 0L
    private var adaptiveJob: Job? = null
    @Volatile
    private var lastVideoRelMs: Long = 0L
    @Volatile
    private var lastVideoFrameAtMs: Long = 0L
    // Guards compound adaptive state transitions (baseline + state +
    // deadline, suspend + state, restore + state). The @Volatile fields
    // give cross-thread visibility; this lock gives atomicity for
    // transitions that touch several fields together. It is only ever
    // held for field updates, never across setSurface/setParameters
    // calls, so it cannot stall the codec callback thread.
    private val adaptiveLock = Any()
    private var chatOverlay: ChatOverlay? = null
    private var chatAvailable = false
    private var chatVisible = false
    private var notificationText = ""
    private val mainHandler = Handler(Looper.getMainLooper())
    private val displayManager by lazy { getSystemService(DisplayManager::class.java) }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { Log.i("StreamService", "DISP added $id") }
        override fun onDisplayRemoved(id: Int) { Log.i("StreamService", "DISP removed $id") }
        override fun onDisplayChanged(id: Int) {
            displayManager.getDisplay(id)?.let {
                Log.i("StreamService", "DISP changed $id rot=${it.rotation} state=${it.state} hz=${it.refreshRate}")
            }
        }
    }
    private var tinyKeyframes = 0
    private fun watchBlank(bytes: Int, keyframe: Boolean) {
        if (!keyframe) return
        if (bytes < 5_000) {
            if (++tinyKeyframes == 2) Log.w("StreamService", "BLANK_SUSPECT keyframe=$bytes B")
        } else {
            if (tinyKeyframes >= 2) Log.w("StreamService", "BLANK_CLEARED")
            tinyKeyframes = 0
        }
    }
    private var libLoaded = false
    private val videoFramesPushed = AtomicLong(0)
    private val audioFramesPushed = AtomicLong(0)
    private var streamStartedAtMs: Long = 0
    private var dualStreamReadyAtMs: Long = -1
    private var videoFormatAtMs: Long = -1
    private var audioFormatAtMs: Long = -1
    private var prevYoutubeState: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Diagnostics.init(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStreaming()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_RECORDING -> {
                pauseRecording()
                return START_STICKY
            }
            ACTION_RESUME_RECORDING -> {
                resumeRecording()
                return START_STICKY
            }
            ACTION_SHOW_CHAT -> {
                showChatOverlay()
                return START_STICKY
            }
            ACTION_HIDE_CHAT -> {
                hideChatOverlay()
                return START_STICKY
            }
            ACTION_SET_CHAT_ENABLED -> {
                if (!running.get()) { stopSelf(); return START_NOT_STICKY }
                if (intent.getBooleanExtra(EXTRA_CHAT_ENABLED, true)) {
                    startChatIfEnabled()
                } else {
                    stopChat()
                }
                return START_STICKY
            }
            ACTION_START, ACTION_RECORD -> {
                if (running.get()) return START_STICKY
                val recordOnly = intent.action == ACTION_RECORD
                val youtubeUrl = intent.getStringExtra(EXTRA_YOUTUBE_URL).orEmpty()
                val youtubeKey = intent.getStringExtra(EXTRA_YOUTUBE_KEY).orEmpty()
                source = intent.getStringExtra(EXTRA_SOURCE) ?: SOURCE_SCREEN
                val quality = intent.getStringExtra(EXTRA_QUALITY) ?: QUALITY_720P60
                val streamOrientation = intent.getStringExtra(EXTRA_STREAM_ORIENTATION)
                    ?: STREAM_ORIENT_HORIZONTAL
                val bitrateKbps = intent.getIntExtra(EXTRA_BITRATE, 0)
                audioSource = intent.getStringExtra(EXTRA_AUDIO_SOURCE) ?: AUDIO_MIC
                val recResolution = intent.getStringExtra(EXTRA_REC_RESOLUTION) ?: REC_RES_720P
                val recFps = intent.getIntExtra(EXTRA_REC_FPS, 60)
                val recBitrateKbps = intent.getIntExtra(EXTRA_REC_BITRATE, 8000)
                val recCodec = intent.getStringExtra(EXTRA_REC_CODEC) ?: REC_CODEC_H265
                val recSaveLocation = intent.getStringExtra(EXTRA_REC_SAVE_LOCATION) ?: "Movies/LiveStream"
                val recOrientation = intent.getStringExtra(EXTRA_REC_ORIENTATION) ?: REC_ORIENT_AUTO
                val actionLabel = if (recordOnly) "recording" else "live stream"
                val fgsType = if (source == SOURCE_SCREEN) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData: Intent? = if (source == SOURCE_SCREEN) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(EXTRA_RESULT_DATA)
                    }
                } else null
                if (source == SOURCE_SCREEN && resultData == null) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            isRecording = false,
                            error = "Screen capture permission was not granted."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (recordOnly && !hasEnoughFreeSpace()) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            isRecording = false,
                            error = "Not enough free storage to record. Free at least 500 MB and try again."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification(if (recordOnly) "Starting recording…" else "Starting live stream…"),
                        fgsType
                    )
                } catch (e: SecurityException) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            isRecording = false,
                            error = "Could not start $actionLabel: ${e.message}. " +
                                "Allow the camera and microphone permissions, then try again."
                        )
                    }
                    Log.e("StreamService", "startForeground failed", e)
                    stopSelf()
                    return START_NOT_STICKY
                } catch (e: Exception) {
                    updateState { it.copy(isStreaming = false, isRecording = false, error = e.message ?: e.toString()) }
                    Log.e("StreamService", "startForeground failed", e)
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (source == SOURCE_SCREEN) {
                    try {
                        val manager =
                            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        val projection = manager.getMediaProjection(resultCode, resultData!!)
                            ?: throw IllegalStateException("Screen capture permission was denied.")
                        mediaProjection = projection
                        projection.registerCallback(object : MediaProjection.Callback() {
                            override fun onStop() {
                                Log.i("StreamService", "MP onStop")
                                if (running.get()) {
                                    stopStreaming()
                                    stopSelf()
                                }
                            }
                            override fun onCapturedContentResize(width: Int, height: Int) {
                                Log.i("StreamService", "MP contentResize ${width}x$height")
                            }
                            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                                Log.i("StreamService", "MP contentVisible=$isVisible")
                            }
                        }, mainHandler)
                    } catch (e: Exception) {
                        updateState {
                            it.copy(
                                isStreaming = false,
                                isRecording = false,
                                error = "Could not start screen capture: ${e.message}"
                            )
                        }
                        Log.e("StreamService", "getMediaProjection failed", e)
                        stopStreaming()
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }
                scope.launch {
                    if (recordOnly) startRecordingSession(
                        recResolution, recFps, recBitrateKbps, recCodec, recSaveLocation, recOrientation
                    )
                    else startStreaming(youtubeUrl, youtubeKey, quality, bitrateKbps, streamOrientation)
                }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun loadNativeLib(): Boolean {
        if (libLoaded) return true
        return try {
            System.loadLibrary("uniffi_stream_core")
            libLoaded = true
            true
        } catch (e: UnsatisfiedLinkError) {
            updateState {
                it.copy(
                    isStreaming = false,
                    isRecording = false,
                    error = "Native streaming library failed to load: ${e.message}"
                )
            }
            Log.e("StreamService", "native load failed", e)
            false
        }
    }

    private fun resolveQuality(
        qualityName: String,
        bitrateKbps: Int,
        vertical: Boolean = false
    ): Quality {
        val base = qualityFor(qualityName, vertical)
        // 1080p30 is 6..14 Mbps, 720p60 is 2..10 Mbps; a value
        // outside that falls back to the quality's default.
        val minKbps = if (qualityName == QUALITY_1080P30) 6000 else 2000
        val maxKbps = if (qualityName == QUALITY_1080P30) 14000 else 10000
        return if (bitrateKbps in minKbps..maxKbps) base.copy(bitrateKbps = bitrateKbps) else base
    }

    private fun resolveRecResolution(resolution: String, orientation: String = REC_ORIENT_AUTO): Pair<Int, Int> {
        // Recording resolutions are stored landscape (width x height). Auto
        // follows the phone's current orientation; Portrait swaps the
        // dimensions so the clip comes out portrait.
        val isPortrait = when (orientation) {
            REC_ORIENT_PORTRAIT -> true
            REC_ORIENT_LANDSCAPE -> false
            else -> resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        }
        val (w, h) = when (resolution) {
            REC_RES_1080P -> 1920 to 1080
            REC_RES_1440P -> 2560 to 1440
            REC_RES_NATIVE -> {
                val metrics = resources.displayMetrics
                val w = maxOf(metrics.widthPixels, metrics.heightPixels)
                val h = minOf(metrics.widthPixels, metrics.heightPixels)
                w to h
            }
            else -> 1280 to 720
        }
        return if (isPortrait) h to w else w to h
    }

    private fun createEncoders(
        quality: Quality,
        videoCodec: String = REC_CODEC_H264,
        bitrateMode: Int = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
        // Frame dedup is recording-only. Pass true only from the recording
        // path; streaming must send every frame or YouTube sees no data
        // on a static screen. (Do not read the `recording` field here:
        // startRecordingSession calls createEncoders before it sets
        // recording = true.)
        dedupEnabled: Boolean = false,
        // Repeat the previous frame when SurfaceFlinger delivers nothing
        // new within this interval (microseconds). Streaming passes the
        // frame interval so a static screen still yields a steady output;
        // recording leaves it at -1 (no repeat).
        repeatPreviousFrameAfterUs: Long = -1
    ): Pair<VideoEncoder, AudioEncoder> {
        videoPtsBaseUs = -1L
        audioPtsBaseUs = -1L
        recordingPaused = false
        recordingPauseStartedAtMs = 0
        recordingPausedTotalMs = 0
        recordingStartWallMs = 0
        lastVideoRelMs = 0L
        lastVideoFrameAtMs = 0L
        videoFramesPushed.set(0)
        audioFramesPushed.set(0)
        streamStartedAtMs = SystemClock.elapsedRealtime()
        dualStreamReadyAtMs = -1
        videoFormatAtMs = -1
        audioFormatAtMs = -1
        prevYoutubeState = null
        val isHevc = videoCodec == REC_CODEC_H265
        val mimeType = if (isHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        val youtubeVideo = VideoEncoder(
            width = quality.width, height = quality.height, fps = quality.fps, bitrateKbps = quality.bitrateKbps,
            dedupEnabled = dedupEnabled,
            repeatPreviousFrameAfterUs = repeatPreviousFrameAfterUs,
            onOutput = { data, ptsUs, isKeyframe ->
                try {
                    if (videoPtsBaseUs < 0) videoPtsBaseUs = ptsUs
                    val relMs = ((ptsUs - videoPtsBaseUs) / 1000 - recordingPausedTotalMs).coerceAtLeast(0)
                    // Paused: drop the frame — it is never written, and
                    // the relMs offset above keeps the timeline seamless.
                    if (!recording || !recordingPaused) {
                        if (recording) {
                            lastVideoRelMs = relMs
                            lastVideoFrameAtMs = SystemClock.elapsedRealtime()
                        }
                        if (recording && ENABLE_ADAPTIVE_RECORDING) {
                            val nowMs = SystemClock.elapsedRealtime()
                            if (!isKeyframe) lastNonKeyframeAtMs = nowMs
                            if (adaptiveState == AdaptiveState.SUSPENDED &&
                                nowMs - adaptiveSuspendedAtMs > ADAPTIVE_SUSPEND_GRACE_MS) {
                                Log.w("StreamService", "adaptive: frame arrived while suspended — encoder ignores suspend, disabling adaptive capture")
                                adaptiveSuspendVerified = false
                                if (!restoreNormalCapture()) {
                                    mainHandler.post {
                                        failRecording("Screen capture could not be restored, so the recording stopped.")
                                    }
                                }
                            }
                        }
                        val n = videoFramesPushed.incrementAndGet()
                        if (n == 1L || n % 300L == 0L || isKeyframe) {
                            Log.i("StreamService", "video frame #$n rawPtsUs=$ptsUs baseUs=$videoPtsBaseUs relMs=$relMs bytes=${data.size} keyframe=$isKeyframe")
                        }
                        watchBlank(data.size, isKeyframe)
                        pushEncodedVideoPacket(
                            StreamTarget.YOU_TUBE, data,
                            relMs.toUInt(), 0, isKeyframe
                        )
                    }
                } catch (e: Exception) {
                    Log.e("StreamService", "push video packet failed", e)
                }
            },
            onFormatChanged = { params ->
                try {
                    videoFormatAtMs = SystemClock.elapsedRealtime()
                    val sizes = params.joinToString(",") { it.size.toString() }
                    Log.i("StreamService", "fmt-changed isHevc=$isHevc params=${params.size} sizes=[$sizes] at +${videoFormatAtMs - streamStartedAtMs}ms")
                    if (isHevc && params.size >= 3) {
                        val vps = params[0]
                        val sps = params[1]
                        val pps = params[2]
                        Log.i("StreamService", "video seq header HEVC VPS=${vps.size} SPS=${sps.size} PPS=${pps.size} at +${videoFormatAtMs - streamStartedAtMs}ms")
                        setHevcSequenceHeader(vps, sps, pps)
                    } else if (params.size >= 2) {
                        val sps = params[0]
                        val pps = params[1]
                        Log.i("StreamService", "video seq header SPS=${sps.size} PPS=${pps.size} at +${videoFormatAtMs - streamStartedAtMs}ms rtmpReady=${dualStreamReadyAtMs >= 0}")
                        setVideoSequenceHeader(StreamTarget.YOU_TUBE, sps, pps)
                    }
                } catch (e: Exception) {
                    Log.e("StreamService", "set video seq header failed", e)
                }
            },
            mimeType = mimeType,
            bitrateMode = bitrateMode,
            onEncoderError = { e ->
                Log.e("StreamService", "video encoder error", e)
                if (recording) {
                    mainHandler.post {
                        failRecording("Video encoder failed: ${e.message ?: e.toString()}")
                    }
                }
            }
        )
        val audio = AudioEncoder(
            sampleRate = 44100, bitrateKbps = 160,
            onOutput = { data, ptsUs ->
                try {
                    if (audioPtsBaseUs < 0) audioPtsBaseUs = ptsUs
                    val relMs = ((ptsUs - audioPtsBaseUs) / 1000 - recordingPausedTotalMs).coerceAtLeast(0)
                    // Paused: drop the frame — same as video, the relMs
                    // offset keeps the audio timeline seamless.
                    if (!recording || !recordingPaused) {
                        val n = audioFramesPushed.incrementAndGet()
                        if (n == 1L || n % 1000L == 0L) {
                            Log.i("StreamService", "audio frame #$n rawPtsUs=$ptsUs baseUs=$audioPtsBaseUs relMs=$relMs bytes=${data.size}")
                        }
                        pushEncodedAudioPacket(data, relMs.toUInt())
                    }
                } catch (e: Exception) {
                    Log.e("StreamService", "push audio packet failed", e)
                }
            },
            onFormatChanged = { asc ->
                try {
                    audioFormatAtMs = SystemClock.elapsedRealtime()
                    Log.i("StreamService", "audio seq header ASC=${asc.size} at +${audioFormatAtMs - streamStartedAtMs}ms rtmpReady=${dualStreamReadyAtMs >= 0}")
                    setAudioSequenceHeader(asc)
                } catch (e: Exception) {
                    Log.e("StreamService", "set audio seq header failed", e)
                }
            },
            onEncoderError = { e ->
                Log.e("StreamService", "audio encoder error", e)
                if (recording) {
                    mainHandler.post {
                        failRecording("Audio encoder failed: ${e.message ?: e.toString()}")
                    }
                }
            }
        )
        youtubeVideo.configure()
        audio.configure()
        return youtubeVideo to audio
    }

    private fun setupCapture(videoEncoder: VideoEncoder, quality: Quality): Boolean {
        if (source == SOURCE_SCREEN) {
            val projection = mediaProjection
            if (projection == null) {
                updateState {
                    it.copy(isStreaming = false, isRecording = false, error = "Screen capture is not available.")
                }
                return false
            }
            val dpi = resources.displayMetrics.densityDpi
            try {
                displayManager.registerDisplayListener(displayListener, mainHandler)
            } catch (_: Exception) {
            }
            virtualDisplay = try {
                projection.createVirtualDisplay(
                    "LiveStream",
                    quality.width, quality.height, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    videoEncoder.surface, null, null
                )
            } catch (e: Exception) {
                updateState {
                    it.copy(
                        isStreaming = false,
                        isRecording = false,
                        error = "Could not capture the screen: ${e.message}"
                    )
                }
                Log.e("StreamService", "createVirtualDisplay failed", e)
                return false
            }
            if (virtualDisplay == null) {
                updateState {
                    it.copy(isStreaming = false, isRecording = false, error = "Could not capture the screen.")
                }
                return false
            }
        } else {
            val capture = CameraCapture(this)
            camera = capture
            capture.start(listOf(videoEncoder.surface)) { message ->
                updateState { it.copy(error = message) }
                Log.e("StreamService", "camera: $message")
            }
        }
        return true
    }

    // One controller tick per stats poll (2 s). Fast decrease when
    // the send queue backs up, slow increase when it stays empty.
    // The mode stays CBR; only the target moves, between a 500 Kbps
    // floor and the user's setting as ceiling.
    private fun adaptBitrate(stats: DualStreamStats) {
        val now = SystemClock.elapsedRealtime()
        val bytes = stats.youtube.bytesSent.toLong()
        val dropped = stats.youtube.droppedPackets.toLong()
        val queue = stats.youtube.queuePackets.toInt()
        if (adaptLastTickMs == 0L) {
            adaptLastBytes = bytes
            adaptLastDropped = dropped
            adaptLastTickMs = now
            return
        }
        val dtMs = (now - adaptLastTickMs).coerceAtLeast(1)
        val sendRateKbps = ((bytes - adaptLastBytes) * 8 / dtMs).toInt()
        val dropsDelta = dropped - adaptLastDropped
        adaptLastBytes = bytes
        adaptLastDropped = dropped
        adaptLastTickMs = now
        Diagnostics.logEvent(
            "tick yt=${stats.youtube.state.name} queue=$queue br=$adaptCurrentKbps " +
                "sendRate=$sendRateKbps vPushed=${videoFramesPushed.get()} " +
                "vSent=${stats.youtube.videoFramesSent} dropped=$dropped " +
                "reconnects=${stats.youtube.reconnectAttempts}"
        )
        // Let the connection settle and the first keyframes flush
        // before judging the network.
        // Smoothed send rate: this connection stalls to zero for a
        // tick, then flushes at full speed. The average across both
        // is the real uplink capacity, not either tick alone.
        adaptSendRateEwmaKbps = if (adaptSendRateEwmaKbps == 0) sendRateKbps
            else (adaptSendRateEwmaKbps * 7 + sendRateKbps * 3) / 10
        val queueGrowing = queue > adaptLastQueue
        adaptLastQueue = queue
        if (adaptCutCooldownTicks > 0) adaptCutCooldownTicks--
        // Let the connection settle and the first keyframes flush
        // before judging the network.
        if (now - adaptStartedAtMs < 6000) return
        if (stats.youtube.state != ConnectionState.LIVE) return
        // 1500 keeps a watchable picture through a bad patch;
        // below that the stream is mush either way.
        val floor = minOf(1500, adaptCeilingKbps)
        val congested = dropsDelta > 0 || (queue > 300 && queueGrowing)
        when {
            congested && (dropsDelta > 0 || adaptCutCooldownTicks == 0) -> {
                // Aim under the smoothed uplink rate, but move in
                // one measured step so a single stall cannot crash
                // the bitrate to the floor.
                val byCapacity = (adaptSendRateEwmaKbps * 85 / 100)
                    .coerceAtLeast(floor)
                val target = minOf(adaptCurrentKbps * 75 / 100, byCapacity)
                    .coerceIn(floor, adaptCeilingKbps)
                // Remember where congestion happened, but only when
                // data was actually flowing. A dead uplink teaches
                // nothing about the sustainable bitrate.
                // Only learn from a cut near the level we were
                // aiming for. Follow-up cuts while a queue drains
                // start far below capacity and would teach a
                // falsely low cap. Never learn below the measured
                // send-rate capacity either.
                val aimKbps = if (adaptLearnedCapKbps > 0) {
                    minOf(adaptCeilingKbps, adaptLearnedCapKbps)
                } else {
                    adaptCeilingKbps
                }
                if (sendRateKbps > 1000 &&
                    adaptCurrentKbps >= aimKbps * 90 / 100
                ) {
                    // The sustainable level is near the measured
                    // send rate, not 85 percent of a ceiling that
                    // may be far above capacity.
                    val learned = minOf(
                        adaptCurrentKbps * 85 / 100,
                        maxOf(
                            adaptSendRateEwmaKbps * 105 / 100,
                            floor
                        )
                    ).coerceIn(floor, adaptCeilingKbps)
                    adaptLearnedCapKbps = if (adaptLearnedCapKbps == 0) learned
                        else minOf(adaptLearnedCapKbps, learned)
                    adaptLearnedCapAtMs = now
                }
                applyAdaptedBitrate(target, queue, sendRateKbps)
                adaptCooldownTicks = 3
                adaptCutCooldownTicks = 4
            }
            queue < 80 && adaptCurrentKbps < adaptCeilingKbps -> {
                if (adaptCooldownTicks > 0) {
                    adaptCooldownTicks--
                } else {
                    // Decay the learned cap upward over time so a
                    // genuinely improved connection recovers: about
                    // 5 percent per minute of clean streaming.
                    // Faster decay while the connection is clearly
                    // keeping up (empty queue, send rate near the
                    // current bitrate): 10 percent every 20 seconds
                    // instead of 5 percent per minute.
                    // Decay only once actually streaming at the cap
                    // and keeping up there. Decaying during the
                    // climb back up just returns to the ceiling
                    // that failed.
                    val atCap = adaptLearnedCapKbps > 0 &&
                        adaptCurrentKbps >= adaptLearnedCapKbps * 95 / 100
                    val keepingUp = sendRateKbps >= adaptCurrentKbps * 90 / 100
                    if (atCap && keepingUp &&
                        adaptLearnedCapKbps < adaptCeilingKbps &&
                        now - adaptLearnedCapAtMs > 60000
                    ) {
                        adaptLearnedCapKbps = minOf(
                            adaptCeilingKbps,
                            adaptLearnedCapKbps * 105 / 100 + 100
                        )
                        adaptLearnedCapAtMs = now
                    }
                    val climbCeiling = if (adaptLearnedCapKbps > 0) {
                        minOf(adaptCeilingKbps, adaptLearnedCapKbps)
                    } else {
                        adaptCeilingKbps
                    }
                    if (adaptCurrentKbps < climbCeiling) {
                        val step = if (adaptCurrentKbps >= climbCeiling * 80 / 100) {
                            250
                        } else {
                            maxOf(250, adaptCurrentKbps / 10)
                        }
                        val target = minOf(climbCeiling, adaptCurrentKbps + step)
                        applyAdaptedBitrate(target, queue, sendRateKbps)
                    }
                }
            }
        }
    }

    private fun applyAdaptedBitrate(targetKbps: Int, queue: Int, sendRateKbps: Int) {
        if (targetKbps == adaptCurrentKbps) return
        Log.i(
            "StreamService",
            "ADAPT bitrate $adaptCurrentKbps -> $targetKbps Kbps " +
                "(queue=$queue sendRate=$sendRateKbps ceiling=$adaptCeilingKbps)"
        )
        Diagnostics.logEvent(
            "ADAPT bitrate $adaptCurrentKbps -> $targetKbps Kbps " +
                "(queue=$queue sendRate=$sendRateKbps ceiling=$adaptCeilingKbps " +
                "learnedCap=$adaptLearnedCapKbps)"
        )
        adaptCurrentKbps = targetKbps
        youtubeEncoder?.setBitrateKbps(targetKbps)
    }

    private fun startStreaming(
        youtubeUrl: String,
        youtubeKey: String,
        qualityName: String,
        bitrateKbps: Int = 0,
        orientation: String = STREAM_ORIENT_HORIZONTAL
    ) {
        val quality = resolveQuality(
            qualityName, bitrateKbps, orientation == STREAM_ORIENT_VERTICAL
        )
        adaptCeilingKbps = quality.bitrateKbps
        adaptCurrentKbps = quality.bitrateKbps
        adaptLastBytes = 0L
        adaptLastDropped = 0L
        adaptLastTickMs = 0L
        adaptCooldownTicks = 0
        adaptCutCooldownTicks = 0
        adaptLastQueue = 0
        adaptSendRateEwmaKbps = 0
        adaptLearnedCapKbps = 0
        adaptLearnedCapAtMs = 0L
        adaptStartedAtMs = SystemClock.elapsedRealtime()
        updateState { it.copy(quality = qualityName, orientation = orientation) }
        Diagnostics.currentMode = "streaming"
        Diagnostics.currentDetail = "$qualityName ${quality.width}x${quality.height}@${quality.fps} ${quality.bitrateKbps}kbps"
        Diagnostics.logEvent("stream started: $qualityName ${quality.width}x${quality.height}@${quality.fps} ceiling=${quality.bitrateKbps}kbps orientation=$orientation source=$source")
        try {
            if (!loadNativeLib()) {
                stopStreaming()
                stopSelf()
                return
            }
            // Repeat the previous frame so a static screen still yields
            // a steady output. Without this the Surface-input encoder
            // goes idle when SurfaceFlinger delivers nothing new, and
            // YouTube reports no data on a static screen. 100 ms is the
            // scrcpy-proven value: the exact frame interval (16-33 ms)
            // was ignored by the QTI encoder on this device (static
            // screen stayed at ~2-5 fps), so use the larger value the
            // encoder is known to honour. This gives ~10 fps on a static
            // screen, enough to keep YouTube fed.
            val (youtubeVideo, audio) = createEncoders(
                quality,
                repeatPreviousFrameAfterUs = 100_000L
            )
            youtubeEncoder = youtubeVideo
            audioEncoder = audio
            youtubeVideo.start()
            audio.start()

            val config = StreamConfig(
                youtubeRtmpUrl = youtubeUrl,
                youtubeStreamKey = youtubeKey,
                youtubeWidth = quality.width.toUInt(),
                youtubeHeight = quality.height.toUInt(),
                youtubeFps = quality.fps.toUInt(),
                youtubeVideoBitrateKbps = quality.bitrateKbps.toUInt(),
                tiktokRtmpUrl = "",
                tiktokStreamKey = "",
                tiktokWidth = 0u,
                tiktokHeight = 0u,
                tiktokFps = 0u,
                tiktokVideoBitrateKbps = 0u,
                audioBitrateKbps = 160u,
                audioSampleRate = 44100u
            )
            startDualStream(config)
            dualStreamReadyAtMs = SystemClock.elapsedRealtime()
            val videoFmt = if (videoFormatAtMs < 0) "not yet" else "+${videoFormatAtMs - streamStartedAtMs}ms"
            val audioFmt = if (audioFormatAtMs < 0) "not yet" else "+${audioFormatAtMs - streamStartedAtMs}ms"
            Log.i("StreamService", "RTMP connected in ${dualStreamReadyAtMs - streamStartedAtMs}ms videoFormatAt=$videoFmt audioFormatAt=$audioFmt")

            if (!setupCapture(youtubeVideo, quality)) {
                stopStreaming()
                stopSelf()
                return
            }

            startAudioCapture()
            running.set(true)
            updateState { it.copy(isStreaming = true, error = null, source = source) }
            updateNotification("Live")
            startChatIfEnabled()

            statsJob = scope.launch {
                var lastDiagAtMs = 0L
                while (isActive && running.get()) {
                    try {
                        val stats = getStreamStats()
                        val ytState = stats.youtube.state.name
                        adaptBitrate(stats)
                        if (ytState != prevYoutubeState) {
                            Log.i("StreamService", "youtube state ${prevYoutubeState ?: "none"} -> $ytState lastError='${stats.youtube.lastError}'")
                            prevYoutubeState = ytState
                        }
                        // Stats go to their own flow (2 s cadence) so the
                        // Live tab does not recompose every second. Skip the
                        // update entirely while the UI is in the background:
                        // nobody can see the stats, and the recomposition
                        // was keeping the main thread at ~14% with the app
                        // on the home screen. The DIAG log below still runs.
                        if (uiForeground) {
                            updateLiveStats {
                                it.copy(
                                    youtubeState = ytState,
                                    youtubeBytes = stats.youtube.bytesSent.toLong(),
                                    audioFrames = stats.audioFramesSent.toLong(),
                                    youtubeVideoFrames = stats.youtube.videoFramesSent.toLong(),
                                    youtubeDropped = stats.youtube.droppedPackets.toLong(),
                                    youtubeReconnects = stats.youtube.reconnectAttempts.toLong(),
                                    youtubeLastError = stats.youtube.lastError,
                                    youtubeBitrateKbps = adaptCurrentKbps
                                )
                            }
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastDiagAtMs >= 5000) {
                            lastDiagAtMs = now
                            Log.i("StreamService", "DIAG yt=$ytState bytes=${stats.youtube.bytesSent} vPushed=${videoFramesPushed.get()} vSent=${stats.youtube.videoFramesSent} aPushed=${audioFramesPushed.get()} aSent=${stats.audioFramesSent} dropped=${stats.youtube.droppedPackets} queue=${stats.youtube.queuePackets} br=$adaptCurrentKbps reconnects=${stats.youtube.reconnectAttempts} err='${stats.youtube.lastError}' vBaseUs=$videoPtsBaseUs aBaseUs=$audioPtsBaseUs")
                        }
                    } catch (_: Exception) {
                    }
                    delay(2000)
                }
            }
            keyframeJob = scope.launch {
                var rustKeyframeRequests = 0L
                while (isActive && running.get()) {
                    try {
                        if (consumeKeyframeRequest(StreamTarget.YOU_TUBE)) {
                            rustKeyframeRequests++
                            Log.i("StreamService", "keyframe requested by Rust core #$rustKeyframeRequests at +${SystemClock.elapsedRealtime() - streamStartedAtMs}ms")
                            youtubeEncoder?.requestSyncFrame()
                        }
                    } catch (_: Exception) {
                    }
                    delay(500)
                }
            }
        } catch (e: StreamException) {
            updateState { it.copy(isStreaming = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "start failed", e)
            stopStreaming()
            stopSelf()
        } catch (e: Exception) {
            updateState { it.copy(isStreaming = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "start failed", e)
            stopStreaming()
            stopSelf()
        } catch (e: Throwable) {
            updateState { it.copy(isStreaming = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "start failed", e)
            stopStreaming()
            stopSelf()
        }
    }

    private fun hasEnoughFreeSpace(): Boolean {
        return try {
            val dir = getExternalFilesDir(null) ?: return false
            StatFs(dir.absolutePath).availableBytes >= MIN_FREE_SPACE_BYTES
        } catch (_: Exception) {
            false
        }
    }

    private fun createRecordingFile(saveLocation: String): Triple<Uri, ParcelFileDescriptor, String>? {
        val name = "Recording_" +
            SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date()) + ".mp4"
        if (saveLocation.startsWith("content://")) {
            // A folder picked with the system folder picker (a Storage Access
            // Framework tree URI). Create the file inside that folder.
            return try {
                val treeUri = Uri.parse(saveLocation)
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
                val docUri = DocumentsContract.createDocument(
                    contentResolver, parentUri, "video/mp4", name
                ) ?: return null
                val pfd = try {
                    contentResolver.openFileDescriptor(docUri, "w")
                } catch (_: Exception) {
                    null
                } ?: run {
                    try {
                        DocumentsContract.deleteDocument(contentResolver, docUri)
                    } catch (_: Exception) {
                    }
                    return null
                }
                Triple(docUri, pfd, name)
            } catch (_: Exception) {
                null
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, saveLocation)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
        ) ?: return null
        val pfd = try {
            contentResolver.openFileDescriptor(uri, "w")
        } catch (_: Exception) {
            null
        } ?: run {
            contentResolver.delete(uri, null, null)
            return null
        }
        return Triple(uri, pfd, name)
    }

    private fun startRecordingSession(
        resolution: String,
        fps: Int,
        bitrateKbps: Int,
        codec: String,
        saveLocation: String,
        orientation: String = REC_ORIENT_AUTO
    ) {
        val (width, height) = resolveRecResolution(resolution, orientation)
        val recQuality = Quality(
            width = width,
            height = height,
            fps = fps.coerceIn(15, 60),
            bitrateKbps = bitrateKbps.coerceIn(4000, 16000),
            label = "${width}×${height} @ ${fps}fps"
        )
        updateState { it.copy(quality = "${resolution}_${fps}") }
        Diagnostics.currentMode = "recording"
        Diagnostics.currentDetail = "${width}x${height}@${fps} ${bitrateKbps}kbps $codec"
        Diagnostics.logEvent("recording started: ${width}x${height}@${fps} ${bitrateKbps}kbps $codec")
        try {
            if (!loadNativeLib()) {
                stopStreaming()
                stopSelf()
                return
            }
            val (youtubeVideo, audio) = createEncoders(
                recQuality,
                codec,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
                dedupEnabled = true
            )
            youtubeEncoder = youtubeVideo
            audioEncoder = audio
            youtubeVideo.start()
            audio.start()

            val (uri, pfd, name) = createRecordingFile(saveLocation)
                ?: throw IllegalStateException("Could not create the recording file.")
            recordingUri = uri
            recordingPfd = pfd
            recordingFileName = name
            try {
                startRecording(
                    pfd.fd,
                    recQuality.width.toUInt(),
                    recQuality.height.toUInt(),
                    recQuality.fps.toUInt(),
                    44100u,
                    if (codec == REC_CODEC_H265) VideoCodec.HEVC else VideoCodec.H264
                )
            } catch (e: Exception) {
                try {
                    pfd.close()
                } catch (_: Exception) {
                }
                recordingPfd = null
                contentResolver.delete(uri, null, null)
                recordingUri = null
                recordingFileName = null
                throw e
            }
            recording = true
            recordingStartedAtMs = SystemClock.elapsedRealtime()
            recordingStartWallMs = System.currentTimeMillis()

            if (!setupCapture(youtubeVideo, recQuality)) {
                stopStreaming()
                stopSelf()
                return
            }

            startAudioCapture()
            running.set(true)
            if (ENABLE_ADAPTIVE_RECORDING) {
                lastNonKeyframeAtMs = SystemClock.elapsedRealtime()
                adaptiveState = AdaptiveState.ACTIVE
                adaptiveSuspendVerified = null
                startAdaptiveJob()
            }
            updateState {
                it.copy(
                    isRecording = true,
                    error = null,
                    source = source,
                    recordingStartedAtMs = recordingStartedAtMs,
                    recordingFileName = name,
                    recordingBytes = 0,
                    recordingDurationMs = 0,
                    recordingSaved = null
                )
            }
            updateNotification("Recording. Tap Stop to finish.")

            recordingStatsJob = scope.launch {
                while (isActive && running.get()) {
                    try {
                        val stats = getRecordingStats()
                        if (stats.error.isNotEmpty()) {
                            updateState { it.copy(error = "Recording failed: ${stats.error}") }
                            stopStreaming()
                            stopSelf()
                            break
                        }
                        updateState {
                            it.copy(
                                recordingBytes = stats.bytesWritten.toLong(),
                                recordingDurationMs = stats.durationMs.toLong()
                            )
                        }
                    } catch (_: Exception) {
                    }
                    delay(1000)
                }
            }
        } catch (e: StreamException) {
            updateState { it.copy(isRecording = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "record failed", e)
            stopStreaming()
            stopSelf()
        } catch (e: Exception) {
            updateState { it.copy(isRecording = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "record failed", e)
            stopStreaming()
            stopSelf()
        } catch (e: Throwable) {
            updateState { it.copy(isRecording = false, error = e.message ?: e.toString()) }
            Log.e("StreamService", "record failed", e)
            stopStreaming()
            stopSelf()
        }
    }

    private fun startAdaptiveJob() {
        adaptiveJob?.cancel()
        adaptiveJob = scope.launch {
            while (isActive && running.get() && recording) {
                try {
                    // A user pause is not a static screen — the adaptive
                    // job must not suspend or probe while paused, or it
                    // would fight the pause and resume the encoder.
                    if (!recordingPaused) {
                        val now = SystemClock.elapsedRealtime()
                        when (adaptiveState) {
                        AdaptiveState.ACTIVE -> {
                            if (ENABLE_ADAPTIVE_RECORDING && adaptiveSuspendVerified != false &&
                                now - lastNonKeyframeAtMs >= ADAPTIVE_STATIC_MS) {
                                suspendForAdaptive()
                            }
                        }
                        AdaptiveState.SUSPENDED -> {
                            if (now >= adaptiveNextProbeAtMs) enterAdaptiveProbe()
                        }
                        AdaptiveState.PROBING -> {
                            if (now >= adaptiveProbeDeadlineMs) {
                                val motion = synchronized(adaptiveLock) {
                                    lastNonKeyframeAtMs > adaptiveProbeBaselineMs
                                }
                                if (motion) {
                                    synchronized(adaptiveLock) {
                                        adaptiveState = AdaptiveState.ACTIVE
                                    }
                                    Log.i("StreamService", "adaptive: motion detected, resuming active recording")
                                } else {
                                    suspendForAdaptive()
                                }
                            }
                        }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(100)
            }
        }
    }

    private fun suspendForAdaptive() {
        if (source != SOURCE_SCREEN) return
        val encoder = youtubeEncoder ?: return
        val vd = virtualDisplay ?: return
        var suspended = false
        try {
            if (!encoder.suspendEncoding()) {
                Log.w("StreamService", "adaptive: suspendEncoding failed, leaving recording active")
                return
            }
            suspended = true
            vd.setSurface(null)
            synchronized(adaptiveLock) {
                adaptiveState = AdaptiveState.SUSPENDED
                adaptiveSuspendedAtMs = SystemClock.elapsedRealtime()
                adaptiveNextProbeAtMs = adaptiveSuspendedAtMs + ADAPTIVE_PROBE_INTERVAL_MS
            }
            Log.i("StreamService", "adaptive: suspended encoder + detached VirtualDisplay surface")
        } catch (e: Exception) {
            Log.e("StreamService", "adaptive: suspend failed", e)
            if (suspended && !encoder.resumeEncoding()) {
                failRecording("The video encoder could not restart, so the recording stopped.")
                return
            }
            synchronized(adaptiveLock) {
                adaptiveState = AdaptiveState.ACTIVE
            }
        }
    }

    private fun enterAdaptiveProbe() {
        val encoder = youtubeEncoder ?: return
        val vd = virtualDisplay ?: return
        // Capture the motion baseline and establish PROBING before the
        // encoder can produce a frame. A frame arriving between the
        // resume and the baseline would be folded into the baseline and
        // missed at evaluation, so the probe would wrongly conclude the
        // screen is still static. The baseline + state + deadline are
        // set atomically under adaptiveLock; the resume itself happens
        // after, and the few milliseconds it takes are negligible inside
        // the 300 ms probe window.
        synchronized(adaptiveLock) {
            adaptiveProbeBaselineMs = lastNonKeyframeAtMs
            adaptiveState = AdaptiveState.PROBING
            adaptiveProbeDeadlineMs = SystemClock.elapsedRealtime() + ADAPTIVE_PROBE_MS
        }
        try {
            vd.setSurface(encoder.surface)
        } catch (e: Exception) {
            Log.e("StreamService", "adaptive: probe reattach failed, stopping recording", e)
            failRecording("Screen capture was lost, so the recording stopped.")
            return
        }
        if (!encoder.resumeEncoding()) {
            failRecording("The video encoder could not restart, so the recording stopped.")
            return
        }
        encoder.requestSyncFrame()
        Log.i("StreamService", "adaptive: probing for motion")
    }

    private fun restoreNormalCapture(): Boolean {
        val needsRestore = synchronized(adaptiveLock) {
            adaptiveState == AdaptiveState.SUSPENDED || adaptiveState == AdaptiveState.PROBING
        }
        if (!needsRestore) {
            synchronized(adaptiveLock) {
                adaptiveState = AdaptiveState.ACTIVE
            }
            return true
        }
        val encoder = youtubeEncoder
        val vd = virtualDisplay
        if (encoder == null || vd == null) return false
        var surfaceOk = true
        var encoderOk = true
        try {
            vd.setSurface(encoder.surface)
        } catch (_: Exception) {
            surfaceOk = false
        }
        try {
            if (!encoder.resumeEncoding()) encoderOk = false
        } catch (_: Exception) {
            encoderOk = false
        }
        if (surfaceOk && encoderOk) {
            try {
                encoder.requestSyncFrame()
            } catch (_: Exception) {
            }
            synchronized(adaptiveLock) {
                adaptiveState = AdaptiveState.ACTIVE
            }
            return true
        }
        return false
    }

    private fun failRecording(message: String) {
        Log.e("StreamService", "adaptive: $message")
        adaptiveSuspendVerified = false
        updateState { it.copy(error = message) }
        stopStreaming()
        stopSelf()
    }

    private fun finalizeRecording(stats: RecordingStats?) {
        val uri = recordingUri
        val name = recordingFileName
        recordingUri = null
        recordingFileName = null
        try {
            recordingPfd?.close()
        } catch (_: Exception) {
        }
        recordingPfd = null
        if (uri == null || name == null) {
            updateState { it.copy(isRecording = false) }
            return
        }
        if (stats != null && stats.videoFrames > 0uL) {
            // MediaStore files are created IS_PENDING=1 and only become visible
            // once cleared here. Files in a picked folder (Storage Access
            // Framework) have no pending flag — they are visible already.
            if (uri.authority == MediaStore.AUTHORITY) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    Log.e("StreamService", "finalize recording failed", e)
                }
            }
            val partial = if (stats.error.isNotEmpty()) " (partial: ${stats.error})" else ""
            updateState {
                it.copy(
                    isRecording = false,
                    recordingSaved = "Saved $name · ${formatDuration(stats.durationMs.toLong())} · ${formatBytes(stats.bytesWritten.toLong())}$partial"
                )
            }
        } else {
            try {
                contentResolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            updateState {
                it.copy(
                    isRecording = false,
                    recordingSaved = "Recording too short, so nothing was saved."
                )
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024) return "%.1f MB".format(mb)
        val gb = mb / 1024.0
        return "%.2f GB".format(gb)
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%d:%02d".format(minutes, seconds)
    }

    private fun startAudioCapture() {
        val sampleRate = 44100
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuffer, 8192)
        val projection = mediaProjection
        val useInternal = audioSource != AUDIO_MIC && source == SOURCE_SCREEN && projection != null
        val useMic = audioSource != AUDIO_INTERNAL || !useInternal
        if (audioSource != AUDIO_MIC && !useInternal) {
            Log.w("StreamService", "internal audio unavailable (needs screen capture) — using mic only")
        }
        val micRecord: AudioRecord? = if (useMic) {
            try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize
                )
            } catch (e: Exception) {
                Log.e("StreamService", "mic record failed", e)
                null
            }
        } else {
            null
        }
        val internalRecord: AudioRecord? = if (useInternal) {
            try {
                val config = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .build()
            } catch (e: Exception) {
                Log.e("StreamService", "internal audio record failed", e)
                null
            }
        } else {
            null
        }
        if (micRecord == null && internalRecord == null) {
            updateState { it.copy(error = "Could not start audio capture.") }
            return
        }
        if (useInternal && internalRecord == null) {
            Log.w("StreamService", "internal audio failed — continuing with mic only")
        }
        audioRecord = micRecord
        internalAudioRecord = internalRecord
        audioRunning = true
        val encoder = audioEncoder
        val thread = Thread {
            val frameBytes = 4096
            val micPcm = ByteArray(frameBytes)
            val internalPcm = ByteArray(frameBytes)
            val mixed = ByteArray(frameBytes)
            var samplesRead = 0L
            try {
                micRecord?.startRecording()
                internalRecord?.startRecording()
            } catch (e: Exception) {
                updateState { it.copy(error = "audio start failed: ${e.message}") }
                return@Thread
            }
            while (audioRunning) {
                if (micRecord != null && internalRecord != null) {
                    val micRead = readFully(micRecord, micPcm)
                    val intRead = readFully(internalRecord, internalPcm)
                    if (micRead <= 0 || intRead <= 0) break
                    val n = minOf(micRead, intRead)
                    mixPcm(micPcm, internalPcm, mixed, n)
                    val ptsUs = samplesRead * 1_000_000L / sampleRate
                    samplesRead += n / 2
                    encoder?.encode(mixed.copyOf(n), ptsUs)
                } else {
                    val record = micRecord ?: internalRecord ?: break
                    val pcm = ByteArray(frameBytes)
                    val read = readFully(record, pcm)
                    if (read <= 0) break
                    val ptsUs = samplesRead * 1_000_000L / sampleRate
                    samplesRead += read / 2
                    encoder?.encode(pcm.copyOf(read), ptsUs)
                }
            }
        }
        audioThread = thread
        thread.start()
    }

    private fun readFully(record: AudioRecord, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val read = try {
                record.read(buf, offset, buf.size - offset)
            } catch (_: Exception) {
                return -1
            }
            if (read <= 0) return if (offset == 0) read else offset
            offset += read
        }
        return offset
    }

    private fun mixPcm(a: ByteArray, b: ByteArray, out: ByteArray, bytes: Int) {
        var i = 0
        while (i < bytes) {
            val sa = (a[i].toInt() and 0xFF) or (a[i + 1].toInt() shl 8)
            val sb = (b[i].toInt() and 0xFF) or (b[i + 1].toInt() shl 8)
            var mixed = sa + sb
            if (mixed > 32767) mixed = 32767
            if (mixed < -32768) mixed = -32768
            out[i] = (mixed and 0xFF).toByte()
            out[i + 1] = (mixed shr 8).toByte()
            i += 2
        }
    }

    private fun startChatIfEnabled() {
        val enabled = SecurePrefs.prefs(this)
            .getBoolean("chat_overlay_enabled", true)
        if (!enabled) { Log.d("StreamService", "chat disabled in prefs"); return }
        if (!YouTubeAuth.isSignedIn(this)) { Log.d("StreamService", "chat not starting: not signed in"); return }
        if (!Settings.canDrawOverlays(this)) { Log.d("StreamService", "chat not starting: no overlay permission"); return }
        chatAvailable = true
        Log.d("StreamService", "chat polling started; overlay shown automatically")
        ChatManager.start(applicationContext, scope)
        showChatOverlay()
    }

    private fun showChatOverlay() {
        if (!chatAvailable) return
        chatVisible = true
        Handler(Looper.getMainLooper()).post {
            try {
                val existing = chatOverlay
                if (existing != null) {
                    if (!existing.isShowing) existing.show()
                } else {
                    val overlay = ChatOverlay(this)
                    chatOverlay = overlay
                    overlay.show()
                }
            } catch (e: Exception) {
                Log.e("StreamService", "chat overlay failed", e)
            }
        }
        if (running.get()) updateNotification(notificationText)
    }

    private fun hideChatOverlay() {
        chatVisible = false
        Handler(Looper.getMainLooper()).post {
            try {
                chatOverlay?.hideUi()
            } catch (_: Exception) {
            }
        }
        if (running.get()) updateNotification(notificationText)
    }

    private fun stopChat() {
        chatAvailable = false
        chatVisible = false
        ChatManager.stop()
        if (running.get()) updateNotification("Live")
        Handler(Looper.getMainLooper()).post {
            try {
                chatOverlay?.hide()
            } catch (_: Exception) {
            }
            chatOverlay = null
        }
    }

    // User pause/resume for recording (notification Pause/Resume
    // button). Pausing drops video and audio packets in onOutput and
    // the paused time is subtracted from later packets' relMs, so the
    // MP4 skips the paused time. The encoders keep running — a pause
    // can never break the recording the way a suspend/resume could.
    private fun pauseRecording() {
        if (!recording || recordingPaused) return
        recordingPaused = true
        recordingPauseStartedAtMs = SystemClock.elapsedRealtime()
        updateState { it.copy(isRecordingPaused = true) }
        updateNotification(pausedNotificationText())
    }

    private fun resumeRecording() {
        if (!recording || !recordingPaused) return
        recordingPausedTotalMs += SystemClock.elapsedRealtime() - recordingPauseStartedAtMs
        recordingPauseStartedAtMs = 0
        recordingPaused = false
        // If the encoder was adaptively suspended when the user paused,
        // it is still suspended now — reattach the display and resume
        // it, or no video frames arrive after the resume and the
        // recording goes black. restoreNormalCapture is a no-op when
        // the capture is already active, and it requests a sync frame
        // itself; the extra request below is harmless. Camera has no
        // VirtualDisplay and is never adaptively suspended, so it
        // needs no restore.
        if (source == SOURCE_SCREEN && !restoreNormalCapture()) {
            Log.w("StreamService", "resume: restoreNormalCapture failed — video may stay black")
        }
        youtubeEncoder?.requestSyncFrame()
        updateState { it.copy(isRecordingPaused = false) }
        updateNotification("Recording. Tap Stop to finish.")
    }

    private fun pausedNotificationText(): String {
        val frozenMs = (recordingPauseStartedAtMs - recordingStartedAtMs - recordingPausedTotalMs)
            .coerceAtLeast(0)
        return "Paused at ${formatRecDuration(frozenMs)}. Tap Resume to continue."
    }

    private fun formatRecDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%d:%02d".format(minutes, seconds)
    }

    private fun stopStreaming() {
        Diagnostics.logEvent("stopped (was ${Diagnostics.currentMode})")
        Diagnostics.currentMode = "idle"
        Diagnostics.currentDetail = ""
        adaptiveJob?.cancel()
        adaptiveJob = null
        restoreNormalCapture()
        running.set(false)
        stopChat()
        statsJob?.cancel()
        keyframeJob?.cancel()
        recordingStatsJob?.cancel()
        statsJob = null
        keyframeJob = null
        recordingStatsJob = null
        audioRunning = false
        try {
            displayManager.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {
        }
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        try {
            internalAudioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            internalAudioRecord?.release()
        } catch (_: Exception) {
        }
        internalAudioRecord = null
        try {
            audioThread?.join(1000)
        } catch (_: Exception) {
        }
        audioThread = null
        try {
            camera?.stop()
        } catch (_: Exception) {
        }
        camera = null
        try {
            youtubeEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            audioEncoder?.stop()
        } catch (_: Exception) {
        }
        youtubeEncoder = null
        audioEncoder = null
        if (recording) {
            recording = false
            try {
                // If paused at stop, the video ends at the pause, not
                // now — otherwise the paused time is added back as a
                // frozen frame on the last video frame.
                val endNowMs = if (recordingPaused) recordingPauseStartedAtMs
                else SystemClock.elapsedRealtime()
                val videoEndMs = if (lastVideoFrameAtMs > 0L) {
                    (lastVideoRelMs + (endNowMs - lastVideoFrameAtMs)).coerceAtLeast(0)
                } else {
                    0L
                }
                finalizeRecording(stopRecording(videoEndMs.toUInt()))
            } catch (e: Exception) {
                Log.e("StreamService", "stop recording failed", e)
                finalizeRecording(null)
            }
        } else {
            try {
                stopDualStream()
            } catch (_: Exception) {
            }
        }
        recordingPaused = false
        recordingPauseStartedAtMs = 0
        recordingPausedTotalMs = 0
        recordingStartWallMs = 0
        updateState { it.copy(isStreaming = false, isRecording = false, isRecordingPaused = false) }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        stopStreaming()
        scopeJob.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.stream_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val stopIntent = Intent(this, StreamService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .setOngoing(true)
        if (recording) {
            // Pause/Resume action, label follows the current state.
            // Distinct request codes so a stale Pause can never fire
            // after a resume (and vice versa).
            val pauseResumeIntent = Intent(this, StreamService::class.java).apply {
                action = if (recordingPaused) ACTION_RESUME_RECORDING else ACTION_PAUSE_RECORDING
            }
            val pauseResumePending = PendingIntent.getService(
                this, if (recordingPaused) 3 else 2, pauseResumeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_media_pause,
                if (recordingPaused) "Resume" else "Pause",
                pauseResumePending
            )
            if (!recordingPaused && recordingStartWallMs > 0) {
                // Live-updating elapsed timer in the notification.
                // The chronometer counts from the wall-clock start
                // plus the completed paused time, so it excludes
                // pauses; the system redraws it every second without
                // re-issuing the notification. While paused there is
                // no chronometer — the text carries the frozen time.
                builder.setUsesChronometer(true)
                    .setWhen(recordingStartWallMs + recordingPausedTotalMs)
            }
        }
        if (chatAvailable) {
            val chatIntent = Intent(this, StreamService::class.java).apply {
                action = if (chatVisible) ACTION_HIDE_CHAT else ACTION_SHOW_CHAT
            }
            val chatPending = PendingIntent.getService(
                this, if (chatVisible) 4 else 1, chatIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_dialog_email,
                if (chatVisible) "Hide chat" else "Show chat",
                chatPending
            )
        }
        return builder.build()
    }

    private fun updateNotification(text: String) {
        notificationText = text
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
