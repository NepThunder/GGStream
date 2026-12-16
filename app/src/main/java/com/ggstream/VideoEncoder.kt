package com.ggstream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer

class VideoEncoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateKbps: Int,
    private val onOutput: (data: ByteArray, ptsUs: Long, isKeyframe: Boolean) -> Unit,
    private val onFormatChanged: (params: List<ByteArray>) -> Unit,
    private val mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC,
    private val bitrateMode: Int = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
    private val onEncoderError: ((e: MediaCodec.CodecException) -> Unit)? = null,
    // Frame dedup is recording-only. A live stream must send every frame:
    // on a static screen the dedup drops nearly all frames, so YouTube
    // receives almost no video data ("No data" / very low bitrate).
    // Recordings are fine with dedup because the MP4 recorder holds a
    // frame and writes it with a long duration until the next one arrives.
    private val dedupEnabled: Boolean = false,
    // Repeat the previous frame when no new frame arrives within this
    // interval (microseconds). A Surface-input encoder only outputs when
    // SurfaceFlinger delivers a new frame, so on a static screen it goes
    // idle and YouTube gets no data. Live streaming sets this to 100 ms
    // (the scrcpy-proven value) so the encoder keeps emitting ~10 fps
    // even when nothing changes. Recordings leave it at -1 (no repeat)
    // so a static recording does not waste space on repeated frames.
    private val repeatPreviousFrameAfterUs: Long = -1
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    @Volatile
    private var running = false
    private var lastOutput: ByteArray? = null
    private var lastRawSize: Int = -1
    private var lastRawHash: Int = 0

    val surface: Surface
        get() = inputSurface ?: throw IllegalStateException("encoder not configured")

    fun configure() {
        val format = MediaFormat.createVideoFormat(mimeType, width, height)
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        )
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
        format.setInteger(MediaFormat.KEY_BITRATE_MODE, bitrateMode)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        if (repeatPreviousFrameAfterUs > 0) {
            format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, repeatPreviousFrameAfterUs)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            format.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
        }
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        val codec = MediaCodec.createEncoderByType(mimeType)
        codec.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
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
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isKeyframe = (info.flags and MediaCodec.BUFFER_FLAG_SYNC_FRAME) != 0
                    if (buffer != null && info.size > 0) {
                        if (dedupEnabled && !isConfig && !isKeyframe) {
                            if (info.size < 2048) {
                                val hash = hashBuffer(buffer, info.offset, info.size)
                                if (info.size == lastRawSize && hash == lastRawHash) return
                                lastRawSize = info.size
                                lastRawHash = hash
                            } else {
                                lastRawSize = info.size
                                lastRawHash = 0
                            }
                        }
                        val data = readAnnexB(buffer, info.offset, info.size)
                        if (isConfig) {
                            val nalus = splitAnnexB(data)
                            if (nalus.isNotEmpty()) onFormatChanged(nalus)
                        } else {
                            val isDuplicate = dedupEnabled && data.contentEquals(lastOutput)
                            if (isKeyframe || !isDuplicate) {
                                if (!isKeyframe) lastOutput = data
                                onOutput(data, info.presentationTimeUs, isKeyframe)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e("VideoEncoder", "output buffer failed", e)
                } finally {
                    try {
                        codec.releaseOutputBuffer(index, false)
                    } catch (_: Exception) {
                    }
                }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.e("VideoEncoder", "encoder error", e)
                try {
                    onEncoderError?.invoke(e)
                } catch (_: Exception) {
                }
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                if (!running) return
                val params = ArrayList<ByteArray>()
                for (i in 0 until 3) {
                    val csd = format.getByteBuffer("csd-$i")?.let { toBytes(it) } ?: break
                    params.add(csd)
                }
                if (params.isNotEmpty()) onFormatChanged(params)
            }
        })
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        this.codec = codec
    }

    fun start() {
        val codec = codec ?: throw IllegalStateException("encoder not configured")
        running = true
        codec.start()
    }

    fun setBitrateKbps(kbps: Int) {
        val codec = codec ?: return
        try {
            val params = Bundle()
            params.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, kbps * 1000)
            codec.setParameters(params)
        } catch (_: Exception) {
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

    fun suspendEncoding(): Boolean {
        val codec = codec ?: return false
        return try {
            val params = Bundle()
            params.putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 1)
            codec.setParameters(params)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun resumeEncoding(): Boolean {
        val codec = codec ?: return false
        return try {
            val params = Bundle()
            params.putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
            codec.setParameters(params)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stop() {
        running = false
        lastOutput = null
        lastRawSize = -1
        lastRawHash = 0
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
    }

    private fun hashBuffer(buffer: ByteBuffer, offset: Int, size: Int): Int {
        var h = 2166136261.toInt()
        val end = offset + size
        var i = offset
        while (i < end) {
            h = h xor (buffer.get(i).toInt() and 0xFF)
            h *= 16777619
            i++
        }
        return h
    }

    private fun toBytes(buffer: ByteBuffer): ByteArray {
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return bytes
    }

    private fun readAnnexB(buffer: ByteBuffer, offset: Int, size: Int): ByteArray {
        val dup = buffer.duplicate()
        dup.position(offset)
        dup.limit(offset + size)
        val head = ByteArray(minOf(4, size))
        dup.get(head)
        val startsWithStartCode = size >= 3 &&
            head[0] == 0.toByte() && head[1] == 0.toByte() &&
            (head[2] == 1.toByte() || (size >= 4 && head[2] == 0.toByte() && head[3] == 1.toByte()))
        if (startsWithStartCode) {
            val out = ByteArray(size)
            dup.position(offset)
            dup.get(out)
            return out
        }
        var total = 0
        var pos = offset
        while (pos + 4 <= offset + size) {
            val nalSize = ((buffer.get(pos).toInt() and 0xFF) shl 24) or
                ((buffer.get(pos + 1).toInt() and 0xFF) shl 16) or
                ((buffer.get(pos + 2).toInt() and 0xFF) shl 8) or
                (buffer.get(pos + 3).toInt() and 0xFF)
            if (nalSize <= 0 || pos + 4 + nalSize > offset + size) break
            total += 4 + nalSize
            pos += 4 + nalSize
        }
        if (total == 0) {
            val out = ByteArray(size)
            dup.position(offset)
            dup.get(out)
            return out
        }
        val out = ByteArray(total)
        var outPos = 0
        pos = offset
        while (pos + 4 <= offset + size && outPos + 4 <= total) {
            val nalSize = ((buffer.get(pos).toInt() and 0xFF) shl 24) or
                ((buffer.get(pos + 1).toInt() and 0xFF) shl 16) or
                ((buffer.get(pos + 2).toInt() and 0xFF) shl 8) or
                (buffer.get(pos + 3).toInt() and 0xFF)
            if (nalSize <= 0 || pos + 4 + nalSize > offset + size) break
            out[outPos++] = 0
            out[outPos++] = 0
            out[outPos++] = 0
            out[outPos++] = 1
            dup.position(pos + 4)
            dup.get(out, outPos, nalSize)
            outPos += nalSize
            pos += 4 + nalSize
        }
        return if (outPos == total) out else out.copyOf(outPos)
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
    }
}
