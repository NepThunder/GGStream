package com.ggstream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer

class VideoEncoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateKbps: Int,
    private val onOutput: (data: ByteArray, ptsUs: Long, isKeyframe: Boolean) -> Unit,
    private val onFormatChanged: (params: List<ByteArray>) -> Unit,
    private val mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var drainThread: HandlerThread? = null
    @Volatile
    private var running = false

    val surface: Surface
        get() = inputSurface ?: throw IllegalStateException("encoder not configured")

    fun configure() {
        val format = MediaFormat.createVideoFormat(mimeType, width, height)
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        )
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
        format.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            format.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
        }
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        val codec = MediaCodec.createEncoderByType(mimeType)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        this.codec = codec
    }

    fun start() {
        val codec = codec ?: throw IllegalStateException("encoder not configured")
        running = true
        codec.start()
        val thread = HandlerThread("video-drain").apply { start() }
        drainThread = thread
        Handler(thread.looper).post { drainLoop() }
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
                val params = ArrayList<ByteArray>()
                for (i in 0 until 3) {
                    val csd = format.getByteBuffer("csd-$i")?.let { toBytes(it) } ?: break
                    params.add(csd)
                }
                if (params.isNotEmpty()) onFormatChanged(params)
                continue
            }
            if (index < 0) continue
            try {
                val buffer = codec.getOutputBuffer(index)
                val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                val isKeyframe = (info.flags and MediaCodec.BUFFER_FLAG_SYNC_FRAME) != 0
                if (buffer != null && info.size > 0) {
                    val data = toBytes(buffer, info.offset, info.size)
                    if (isConfig) {
                        val nalus = splitAnnexB(data)
                        if (nalus.isNotEmpty()) onFormatChanged(nalus)
                    } else {
                        onOutput(toAnnexB(data), info.presentationTimeUs, isKeyframe)
                    }
                }
            } catch (_: Exception) {
                break
            } finally {
                try {
                    codec.releaseOutputBuffer(index, false)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun requestSyncFrame() {
        val codec = codec ?: return
        try {
            val params = Bundle()
            params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            codec.setParameters(params)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        running = false
        drainThread?.quitSafely()
        try {
            inputSurface?.release()
        } catch (_: Exception) {
        }
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        codec = null
        inputSurface = null
        drainThread = null
    }

    private fun toBytes(buffer: ByteBuffer): ByteArray {
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return bytes
    }

    private fun toBytes(buffer: ByteBuffer, offset: Int, size: Int): ByteArray {
        val dup = buffer.duplicate()
        dup.position(offset)
        dup.limit(offset + size)
        val bytes = ByteArray(size)
        dup.get(bytes)
        return bytes
    }

    companion object {
        fun splitAnnexB(data: ByteArray): List<ByteArray> {
            val nalus = ArrayList<ByteArray>()
            var start = -1
            var i = 0
            while (i + 2 < data.size) {
                val isStartCode = (data[i] == 0.toByte() && data[i + 1] == 0.toByte() &&
                    (data[i + 2] == 1.toByte() ||
                        (i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte())))
                if (isStartCode) {
                    if (start >= 0 && i > start) nalus.add(data.copyOfRange(start, i))
                    start = if (data[i + 2] == 1.toByte()) i + 3 else i + 4
                    i = start
                } else {
                    i++
                }
            }
            if (start >= 0 && start < data.size) nalus.add(data.copyOfRange(start, data.size))
            return nalus
        }

        fun toAnnexB(data: ByteArray): ByteArray {
            if (data.size < 4) return data
            val startsWithStartCode =
                (data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 0.toByte() && data[3] == 1.toByte()) ||
                    (data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 1.toByte())
            if (startsWithStartCode) return data
            val out = ArrayList<Byte>()
            var offset = 0
            while (offset + 4 <= data.size) {
                val nalSize = ((data[offset].toInt() and 0xFF) shl 24) or
                    ((data[offset + 1].toInt() and 0xFF) shl 16) or
                    ((data[offset + 2].toInt() and 0xFF) shl 8) or
                    (data[offset + 3].toInt() and 0xFF)
                if (nalSize <= 0 || offset + 4 + nalSize > data.size) break
                out.add(0)
                out.add(0)
                out.add(0)
                out.add(1)
                for (i in 0 until nalSize) out.add(data[offset + 4 + i])
                offset += 4 + nalSize
            }
            if (out.isEmpty()) return data
            val result = ByteArray(out.size)
            for (i in out.indices) result[i] = out[i]
            return result
        }
    }
}
