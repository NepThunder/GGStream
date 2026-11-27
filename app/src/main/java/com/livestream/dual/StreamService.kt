package com.livestream.dual

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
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

data class StreamUiState(
    val isStreaming: Boolean = false,
    val error: String? = null,
    val youtubeState: String = "Idle",
    val tiktokState: String = "Idle",
    val youtubeBytes: Long = 0,
    val tiktokBytes: Long = 0,
    val audioFrames: Long = 0
)

class StreamService : Service() {
    companion object {
        const val ACTION_START = "com.livestream.dual.ACTION_START"
        const val ACTION_STOP = "com.livestream.dual.ACTION_STOP"
        const val EXTRA_YOUTUBE_URL = "youtube_url"
        const val EXTRA_YOUTUBE_KEY = "youtube_key"
        const val EXTRA_TIKTOK_URL = "tiktok_url"
        const val EXTRA_TIKTOK_KEY = "tiktok_key"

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
    private var tiktokEncoder: VideoEncoder? = null
    private var audioEncoder: AudioEncoder? = null
    private var camera: CameraCapture? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    @Volatile
    private var audioRunning = false
    private var statsJob: Job? = null
    private var keyframeJob: Job? = null
    private var libLoaded = false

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
            ACTION_START -> {
                if (running.get()) return START_STICKY
                val youtubeUrl = intent.getStringExtra(EXTRA_YOUTUBE_URL).orEmpty()
                val youtubeKey = intent.getStringExtra(EXTRA_YOUTUBE_KEY).orEmpty()
                val tiktokUrl = intent.getStringExtra(EXTRA_TIKTOK_URL).orEmpty()
                val tiktokKey = intent.getStringExtra(EXTRA_TIKTOK_KEY).orEmpty()
                startForeground(NOTIFICATION_ID, buildNotification("Starting live stream…"))
                scope.launch { startStreaming(youtubeUrl, youtubeKey, tiktokUrl, tiktokKey) }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startStreaming(
        youtubeUrl: String,
        youtubeKey: String,
        tiktokUrl: String,
        tiktokKey: String
    ) {
        try {
            if (!libLoaded) {
                System.loadLibrary("uniffi_stream_core")
                libLoaded = true
            }
            val youtubeVideo = VideoEncoder(
                width = 1280, height = 720, fps = 30, bitrateKbps = 4500,
                onOutput = { data, ptsUs, isKeyframe ->
                    try {
                        pushEncodedVideoPacket(
                            StreamTarget.YOU_TUBE, data,
                            (ptsUs / 1000).toUInt(), 0, isKeyframe
                        )
                    } catch (_: Exception) {
                    }
                },
                onFormatChanged = { sps, pps ->
                    try {
                        setVideoSequenceHeader(StreamTarget.YOU_TUBE, sps, pps)
                    } catch (_: Exception) {
                    }
                }
            )
            val tiktokVideo = VideoEncoder(
                width = 720, height = 1280, fps = 30, bitrateKbps = 3500,
                onOutput = { data, ptsUs, isKeyframe ->
                    try {
                        pushEncodedVideoPacket(
                            StreamTarget.TIK_TOK, data,
                            (ptsUs / 1000).toUInt(), 0, isKeyframe
                        )
                    } catch (_: Exception) {
                    }
                },
                onFormatChanged = { sps, pps ->
                    try {
                        setVideoSequenceHeader(StreamTarget.TIK_TOK, sps, pps)
                    } catch (_: Exception) {
                    }
                }
            )
            val audio = AudioEncoder(
                sampleRate = 44100, bitrateKbps = 128,
                onOutput = { data, ptsUs ->
                    try {
                        pushEncodedAudioPacket(data, (ptsUs / 1000).toUInt())
                    } catch (_: Exception) {
                    }
                },
                onFormatChanged = { asc ->
                    try {
                        setAudioSequenceHeader(asc)
                    } catch (_: Exception) {
                    }
                }
            )
            youtubeVideo.configure()
            tiktokVideo.configure()
            audio.configure()
            youtubeEncoder = youtubeVideo
            tiktokEncoder = tiktokVideo
            audioEncoder = audio

            youtubeVideo.start()
            tiktokVideo.start()
            audio.start()

            val config = StreamConfig(
                youtubeRtmpUrl = youtubeUrl,
                youtubeStreamKey = youtubeKey,
                youtubeWidth = 1280u,
                youtubeHeight = 720u,
                youtubeFps = 30u,
                youtubeVideoBitrateKbps = 4500u,
                tiktokRtmpUrl = tiktokUrl,
                tiktokStreamKey = tiktokKey,
                tiktokWidth = 720u,
                tiktokHeight = 1280u,
                tiktokFps = 30u,
                tiktokVideoBitrateKbps = 3500u,
                audioBitrateKbps = 128u,
                audioSampleRate = 44100u
            )
            startDualStream(config)

            val capture = CameraCapture(this)
            camera = capture
            capture.start(listOf(youtubeVideo.surface, tiktokVideo.surface)) { message ->
                updateState { it.copy(error = message) }
                Log.e("StreamService", "camera: $message")
            }

            startAudioCapture()
            running.set(true)
            updateState { it.copy(isStreaming = true, error = null) }
            updateNotification("Live — streaming to YouTube and TikTok")

            statsJob = scope.launch {
                while (isActive && running.get()) {
                    try {
                        val stats = getStreamStats()
                        updateState {
                            it.copy(
                                youtubeState = stats.youtube.state.name,
                                tiktokState = stats.tiktok.state.name,
                                youtubeBytes = stats.youtube.bytesSent.toLong(),
                                tiktokBytes = stats.tiktok.bytesSent.toLong(),
                                audioFrames = stats.audioFramesSent.toLong()
                            )
                        }
                    } catch (_: Exception) {
                    }
                    delay(1000)
                }
            }
            keyframeJob = scope.launch {
                while (isActive && running.get()) {
                    try {
                        if (consumeKeyframeRequest(StreamTarget.YOU_TUBE)) {
                            youtubeEncoder?.requestSyncFrame()
                        }
                        if (consumeKeyframeRequest(StreamTarget.TIK_TOK)) {
                            tiktokEncoder?.requestSyncFrame()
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

    private fun stopStreaming() {
        running.set(false)
        statsJob?.cancel()
        keyframeJob?.cancel()
        statsJob = null
        keyframeJob = null
        audioRunning = false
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
            tiktokEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            audioEncoder?.stop()
        } catch (_: Exception) {
        }
        youtubeEncoder = null
        tiktokEncoder = null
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
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
