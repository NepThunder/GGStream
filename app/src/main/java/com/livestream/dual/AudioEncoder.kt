package com.livestream.dual

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread

class AudioEncoder(
    private val sampleRate: Int,
    private val bitrateKbps: Int,
    private val onOutput: (data: ByteArray, ptsUs: Long) -> Unit,
    private val onFormatChanged: (asc: ByteArray) -> Unit
) {
    private var codec: MediaCodec? = null
    private var drainThread: HandlerThread? = null
    @Volatile
    private var running = false

    fun configure() {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        this.codec = codec
    }

    fun start() {
        val codec = codec ?: throw IllegalStateException("encoder not configured")
        running = true
        codec.start()
        val thread = HandlerThread("audio-drain").apply { start() }
        drainThread = thread
        Handler(thread.looper).post { drainLoop() }
    }

    fun encode(pcm: ByteArray, ptsUs: Long) {
        val codec = codec ?: return
        val index = try {
            codec.dequeueInputBuffer(10_000)
        } catch (_: Exception) {
            return
        }
        if (index < 0) return
        val buffer = codec.getInputBuffer(index)
        if (buffer == null) {
            codec.queueInputBuffer(index, 0, 0, ptsUs, 0)
            return
        }
        buffer.clear()
        buffer.put(pcm)
        codec.queueInputBuffer(index, 0, pcm.size, ptsUs, 0)
    }

    private fun drainLoop() {
        val codec = codec ?: return
        val info = MediaCodec.BufferInfo()
        while (running) {
            val index = try {
                codec.dequeueOutputBuffer(info, 10_000)
            } catch (_: Exception) {
                break
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val format = codec.outputFormat
                val asc = format.getByteBuffer("csd-0")?.let {
                    val bytes = ByteArray(it.remaining())
                    it.get(bytes)
                    bytes
                }
                if (asc != null) onFormatChanged(asc)
                continue
            }
            if (index < 0) continue
            val buffer = codec.getOutputBuffer(index)
            if (buffer != null && info.size > 0) {
                val dup = buffer.duplicate()
                dup.position(info.offset)
                dup.limit(info.offset + info.size)
                val data = ByteArray(info.size)
                dup.get(data)
                onOutput(data, info.presentationTimeUs)
            }
            codec.releaseOutputBuffer(index, false)
        }
    }

    fun stop() {
        running = false
        drainThread?.quitSafely()
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        codec = null
        drainThread = null
    }
}
