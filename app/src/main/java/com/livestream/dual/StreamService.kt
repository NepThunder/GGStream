package com.livestream.dual

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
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
import uniffi.stream_core.StreamConfig
import uniffi.stream_core.StreamException
import uniffi.stream_core.StreamTarget
import uniffi.stream_core.consumeKeyframeRequest
import uniffi.stream_core.getStreamStats
import uniffi.stream_core.pushEncodedAudioPacket
import uniffi.stream_core.pushEncodedVideoPacket
import uniffi.stream_core.setAudioSequenceHeader
import uniffi.stream_core.setVideoSequenceHeader
import uniffi.stream_core.startDualStream
import uniffi.stream_core.stopDualStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class StreamUiState(
    val isStreaming: Boolean = false,
    val error: String? = null,
    val source: String = StreamService.SOURCE_SCREEN,
    val quality: String = StreamService.QUALITY_720P60,
    val youtubeState: String = "Idle",
    val youtubeBytes: Long = 0,
    val audioFrames: Long = 0,
    val youtubeVideoFrames: Long = 0,
    val youtubeDropped: Long = 0,
    val youtubeReconnects: Long = 0,
    val youtubeLastError: String = ""
)

class StreamService : Service() {
    companion object {
        const val ACTION_START = "com.livestream.dual.ACTION_START"
        const val ACTION_STOP = "com.livestream.dual.ACTION_STOP"
        const val ACTION_SHOW_CHAT = "com.livestream.dual.ACTION_SHOW_CHAT"
        const val ACTION_SET_CHAT_ENABLED = "com.livestream.dual.ACTION_SET_CHAT_ENABLED"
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

        private data class Quality(val width: Int, val height: Int, val fps: Int, val bitrateKbps: Int, val label: String)

        private fun qualityFor(name: String): Quality = when (name) {
            QUALITY_1080P30 -> Quality(1920, 1080, 30, 10000, "1920×1080 @ 30fps")
            else -> Quality(1280, 720, 60, 8000, "1280×720 @ 60fps")
        }

        private const val CHANNEL_ID = "live_stream"
        private const val NOTIFICATION_ID = 1

        private val _state = MutableStateFlow(StreamUiState())
        val state: StateFlow<StreamUiState> = _state.asStateFlow()

        fun updateState(transform: (StreamUiState) -> StreamUiState) {
            _state.value = transform(_state.value)
        }
    }

    private val scopeJob = Job()
    private val scope = CoroutineScope(Dispatchers.IO + scopeJob)
    private val running = AtomicBoolean(false)
    private var youtubeEncoder: VideoEncoder? = null
    private var audioEncoder: AudioEncoder? = null
    private var camera: CameraCapture? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var source: String = SOURCE_SCREEN
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    @Volatile
    private var audioRunning = false
    @Volatile
    private var videoPtsBaseUs: Long = -1L
    @Volatile
    private var audioPtsBaseUs: Long = -1L
    private var statsJob: Job? = null
    private var keyframeJob: Job? = null
    private var chatOverlay: ChatOverlay? = null
    private var chatAvailable = false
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
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStreaming()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW_CHAT -> {
                showChatOverlay()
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
            ACTION_START -> {
                if (running.get()) return START_STICKY
                val youtubeUrl = intent.getStringExtra(EXTRA_YOUTUBE_URL).orEmpty()
                val youtubeKey = intent.getStringExtra(EXTRA_YOUTUBE_KEY).orEmpty()
                source = intent.getStringExtra(EXTRA_SOURCE) ?: SOURCE_SCREEN
                val quality = intent.getStringExtra(EXTRA_QUALITY) ?: QUALITY_720P60
                val bitrateKbps = intent.getIntExtra(EXTRA_BITRATE, 0)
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
                            error = "Screen capture permission was not granted."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification("Starting live stream…"),
                        fgsType
                    )
                } catch (e: SecurityException) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            error = "Could not start live stream: ${e.message}. " +
                                "Allow the camera and microphone permissions, then try again."
                        )
                    }
                    Log.e("StreamService", "startForeground failed", e)
                    stopSelf()
                    return START_NOT_STICKY
                } catch (e: Exception) {
                    updateState { it.copy(isStreaming = false, error = e.message ?: e.toString()) }
                    Log.e("StreamService", "startForeground failed", e)
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (source == SOURCE_SCREEN) {
                    try {
                        val manager =
                            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        val projection = manager.getMediaProjection(resultCode, resultData!!)
                            ?: throw IllegalStateException("MediaProjection is null — screen capture consent was denied or the token is invalid")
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
                                error = "Could not start screen capture: ${e.message}"
                            )
                        }
                        Log.e("StreamService", "getMediaProjection failed", e)
                        stopStreaming()
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }
                scope.launch { startStreaming(youtubeUrl, youtubeKey, quality, bitrateKbps) }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startStreaming(
        youtubeUrl: String,
        youtubeKey: String,
        qualityName: String,
        bitrateKbps: Int = 0
    ) {
        val base = qualityFor(qualityName)
        val quality = if (bitrateKbps in 2000..20000) base.copy(bitrateKbps = bitrateKbps) else base
        updateState { it.copy(quality = qualityName) }
        try {
            if (!libLoaded) {
                try {
                    System.loadLibrary("uniffi_stream_core")
                } catch (e: UnsatisfiedLinkError) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            error = "Native streaming library failed to load: ${e.message}"
                        )
                    }
                    Log.e("StreamService", "native load failed", e)
                    stopStreaming()
                    stopSelf()
                    return
                }
                libLoaded = true
            }
            videoPtsBaseUs = -1L
            audioPtsBaseUs = -1L
            videoFramesPushed.set(0)
            audioFramesPushed.set(0)
            streamStartedAtMs = SystemClock.elapsedRealtime()
            dualStreamReadyAtMs = -1
            videoFormatAtMs = -1
            audioFormatAtMs = -1
            prevYoutubeState = null
            val youtubeVideo = VideoEncoder(
                width = quality.width, height = quality.height, fps = quality.fps, bitrateKbps = quality.bitrateKbps,
                onOutput = { data, ptsUs, isKeyframe ->
                    try {
                        if (videoPtsBaseUs < 0) videoPtsBaseUs = ptsUs
                        val relMs = ((ptsUs - videoPtsBaseUs) / 1000).coerceAtLeast(0)
                        val n = videoFramesPushed.incrementAndGet()
                        if (n == 1L || n % 300L == 0L || isKeyframe) {
                            Log.i("StreamService", "video frame #$n rawPtsUs=$ptsUs baseUs=$videoPtsBaseUs relMs=$relMs bytes=${data.size} keyframe=$isKeyframe")
                        }
                        watchBlank(data.size, isKeyframe)
                        pushEncodedVideoPacket(
                            StreamTarget.YOU_TUBE, data,
                            relMs.toUInt(), 0, isKeyframe
                        )
                    } catch (e: Exception) {
                        Log.e("StreamService", "push video packet failed", e)
                    }
                },
                onFormatChanged = { sps, pps ->
                    try {
                        videoFormatAtMs = SystemClock.elapsedRealtime()
                        Log.i("StreamService", "video seq header SPS=${sps.size} PPS=${pps.size} at +${videoFormatAtMs - streamStartedAtMs}ms rtmpReady=${dualStreamReadyAtMs >= 0}")
                        setVideoSequenceHeader(StreamTarget.YOU_TUBE, sps, pps)
                    } catch (e: Exception) {
                        Log.e("StreamService", "set video seq header failed", e)
                    }
                }
            )
            val audio = AudioEncoder(
                sampleRate = 44100, bitrateKbps = 160,
                onOutput = { data, ptsUs ->
                    try {
                        if (audioPtsBaseUs < 0) audioPtsBaseUs = ptsUs
                        val relMs = ((ptsUs - audioPtsBaseUs) / 1000).coerceAtLeast(0)
                        val n = audioFramesPushed.incrementAndGet()
                        if (n == 1L || n % 1000L == 0L) {
                            Log.i("StreamService", "audio frame #$n rawPtsUs=$ptsUs baseUs=$audioPtsBaseUs relMs=$relMs bytes=${data.size}")
                        }
                        pushEncodedAudioPacket(data, relMs.toUInt())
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
                }
            )
            youtubeVideo.configure()
            audio.configure()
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

            if (source == SOURCE_SCREEN) {
                val projection = mediaProjection
                if (projection == null) {
                    updateState {
                        it.copy(isStreaming = false, error = "Screen capture is not available.")
                    }
                    stopStreaming()
                    stopSelf()
                    return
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
                        youtubeVideo.surface, null, null
                    )
                } catch (e: Exception) {
                    updateState {
                        it.copy(
                            isStreaming = false,
                            error = "Could not capture the screen: ${e.message}"
                        )
                    }
                    Log.e("StreamService", "createVirtualDisplay failed", e)
                    stopStreaming()
                    stopSelf()
                    return
                }
                if (virtualDisplay == null) {
                    updateState {
                        it.copy(isStreaming = false, error = "Could not capture the screen.")
                    }
                    stopStreaming()
                    stopSelf()
                    return
                }
            } else {
                val capture = CameraCapture(this)
                camera = capture
                capture.start(listOf(youtubeVideo.surface)) { message ->
                    updateState { it.copy(error = message) }
                    Log.e("StreamService", "camera: $message")
                }
            }

            startAudioCapture()
            running.set(true)
            updateState { it.copy(isStreaming = true, error = null, source = source) }
            updateNotification(
                if (source == SOURCE_SCREEN) "Live — streaming your screen to YouTube"
                else "Live — streaming to YouTube"
            )
            startChatIfEnabled()

            statsJob = scope.launch {
                var lastDiagAtMs = 0L
                while (isActive && running.get()) {
                    try {
                        val stats = getStreamStats()
                        val ytState = stats.youtube.state.name
                        if (ytState != prevYoutubeState) {
                            Log.i("StreamService", "youtube state ${prevYoutubeState ?: "none"} -> $ytState lastError='${stats.youtube.lastError}'")
                            prevYoutubeState = ytState
                        }
                        updateState {
                            it.copy(
                                youtubeState = ytState,
                                youtubeBytes = stats.youtube.bytesSent.toLong(),
                                audioFrames = stats.audioFramesSent.toLong(),
                                youtubeVideoFrames = stats.youtube.videoFramesSent.toLong(),
                                youtubeDropped = stats.youtube.droppedPackets.toLong(),
                                youtubeReconnects = stats.youtube.reconnectAttempts.toLong(),
                                youtubeLastError = stats.youtube.lastError
                            )
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastDiagAtMs >= 5000) {
                            lastDiagAtMs = now
                            Log.i("StreamService", "DIAG yt=$ytState bytes=${stats.youtube.bytesSent} vPushed=${videoFramesPushed.get()} vSent=${stats.youtube.videoFramesSent} aPushed=${audioFramesPushed.get()} aSent=${stats.audioFramesSent} dropped=${stats.youtube.droppedPackets} reconnects=${stats.youtube.reconnectAttempts} err='${stats.youtube.lastError}' vBaseUs=$videoPtsBaseUs aBaseUs=$audioPtsBaseUs")
                        }
                    } catch (_: Exception) {
                    }
                    delay(1000)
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

    private fun startAudioCapture() {
        val sampleRate = 44100
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuffer, 8192)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize
            )
        } catch (e: Exception) {
            updateState { it.copy(error = "mic failed: ${e.message}") }
            return
        }
        audioRecord = record
        audioRunning = true
        val encoder = audioEncoder
        val thread = Thread {
            val pcm = ByteArray(bufferSize)
            var samplesRead = 0L
            try {
                record.startRecording()
            } catch (e: Exception) {
                updateState { it.copy(error = "mic start failed: ${e.message}") }
                return@Thread
            }
            while (audioRunning) {
                val read = try {
                    record.read(pcm, 0, pcm.size)
                } catch (_: Exception) {
                    break
                }
                if (read > 0) {
                    val ptsUs = samplesRead * 1_000_000L / sampleRate
                    samplesRead += read / 2
                    val chunk = pcm.copyOf(read)
                    encoder?.encode(chunk, ptsUs)
                }
            }
        }
        audioThread = thread
        thread.start()
    }

    private fun startChatIfEnabled() {
        val enabled = SecurePrefs.prefs(this)
            .getBoolean("chat_overlay_enabled", true)
        if (!enabled) { Log.d("StreamService", "chat disabled in prefs"); return }
        if (!YouTubeAuth.isSignedIn(this)) { Log.d("StreamService", "chat not starting: not signed in"); return }
        if (!Settings.canDrawOverlays(this)) { Log.d("StreamService", "chat not starting: no overlay permission"); return }
        chatAvailable = true
        Log.d("StreamService", "chat polling started; overlay hidden until user taps Show chat")
        ChatManager.start(applicationContext, scope)
        updateNotification("Live — tap Show chat in the notification to open chat")
    }

    private fun showChatOverlay() {
        if (!chatAvailable) return
        Handler(Looper.getMainLooper()).post {
            try {
                val existing = chatOverlay
                if (existing != null) {
                    if (!existing.isShowing) existing.show()
                    return@post
                }
                val overlay = ChatOverlay(this)
                chatOverlay = overlay
                overlay.show()
            } catch (e: Exception) {
                Log.e("StreamService", "chat overlay failed", e)
            }
        }
    }

    private fun stopChat() {
        chatAvailable = false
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

    private fun stopStreaming() {
        running.set(false)
        stopChat()
        statsJob?.cancel()
        keyframeJob?.cancel()
        statsJob = null
        keyframeJob = null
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
        try {
            stopDualStream()
        } catch (_: Exception) {
        }
        updateState { it.copy(isStreaming = false) }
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
        if (chatAvailable) {
            val chatIntent = Intent(this, StreamService::class.java).apply { action = ACTION_SHOW_CHAT }
            val chatPending = PendingIntent.getService(
                this, 1, chatIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_dialog_email, "Show chat", chatPending)
        }
        return builder.build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
