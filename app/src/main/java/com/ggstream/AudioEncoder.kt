package com.ggstream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue

class AudioEncoder(
    private val sampleRate: Int,
    private val bitrateKbps: Int,
    private val onOutput: (data: ByteArray, ptsUs: Long) -> Unit,
    private val onFormatChanged: (asc: ByteArray) -> Unit,
    private val onEncoderError: ((e: MediaCodec.CodecException) -> Unit)? = null
) {
    private var codec: MediaCodec? = null
    @Volatile
    private var running = false
    // Input buffers delivered by onInputBufferAvailable (async mode).
    // dequeueInputBuffer cannot be used once a callback is set, so the
    // encoder input must come from this queue instead.
    private val inputBuffers = ConcurrentLinkedQueue<Int>()

    fun configure() {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                if (running) inputBuffers.offer(index)
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                if (!running) {
                    try {
                        codec.releaseOutputBuffer(index, false)
                    } catch (_: Exception) {
                    }
                    return
                }
                try {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        val dup = buffer.duplicate()
                        dup.position(info.offset)
                        dup.limit(info.offset + info.size)
                        val data = ByteArray(info.size)
                        dup.get(data)
                        onOutput(data, info.presentationTimeUs)
                    }
                } catch (e: Exception) {
                    Log.e("AudioEncoder", "output buffer failed", e)
                } finally {
                    try {
                        codec.releaseOutputBuffer(index, false)
                    } catch (_: Exception) {
                    }
                }
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                if (!running) return
                val asc = format.getByteBuffer("csd-0")?.let {
                    val bytes = ByteArray(it.remaining())
                    it.get(bytes)
                    bytes
                }
                if (asc != null) onFormatChanged(asc)
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.e("AudioEncoder", "encoder error", e)
                try {
                    onEncoderError?.invoke(e)
                } catch (_: Exception) {
                }
            }
        })
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        this.codec = codec
    }

    fun start() {
        val codec = codec ?: throw IllegalStateException("encoder not configured")
        running = true
        codec.start()
    }

    fun encode(pcm: ByteArray, ptsUs: Long) {
        val codec = codec ?: return
        var offset = 0
        while (offset < pcm.size) {
            // Async mode: take an input buffer offered by
            // onInputBufferAvailable. If none is available, drop the rest
            // of this PCM chunk rather than blocking the audio thread.
            val index = inputBuffers.poll() ?: return
            val buffer = codec.getInputBuffer(index)
            if (buffer == null) {
                codec.queueInputBuffer(index, 0, 0, ptsUs, 0)
                return
            }
            buffer.clear()
            val chunk = minOf(buffer.remaining(), pcm.size - offset)
            buffer.put(pcm, offset, chunk)
            val chunkPtsUs = ptsUs + (offset / 2) * 1_000_000L / sampleRate
            codec.queueInputBuffer(index, 0, chunk, chunkPtsUs, 0)
            offset += chunk
        }
    }

    fun stop() {
        running = false
        inputBuffers.clear()
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        codec = null
    }
}
