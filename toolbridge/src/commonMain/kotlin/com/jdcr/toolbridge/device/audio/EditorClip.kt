package com.jdcr.toolbridge.device.audio

import com.jdcr.jdcraudiorecord.PcmRecording
import com.jdcr.jdcraudiorecord.config.JdcrPcmFormat
import com.jdcr.jdcraudiorecord.data.JdcrPcmFrame
import com.jdcr.jdcraudiorecord.data.JdcrRecordingInfo
import com.jdcr.jdcraudiorecord.sink.JdcrAudioSink
import com.jdcr.jdcraudiorecord.state.JdcrRecordingState
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioFormat
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import com.jdcr.jdcrmediaplayer.stream.JdcrChunkTransport
import com.jdcr.jdcrmediaplayer.stream.JdcrStreamSpec
import kotlin.uuid.Uuid
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** URL 是只在当前会话中有效的引用，录音不落盘。 */
internal class EditorClip(
    val durationMs: Long,
    private val format: JdcrPcmFormat,
    private val chunks: List<ByteArray>,
) {
    val url = "jdcr-record://${Uuid.random()}"

    suspend fun play(
        onPlaying: suspend () -> Unit,
        create: (JdcrStreamSpec) -> JdcrAudioStreamPlayer,
    ): Boolean {
        val player = create(JdcrStreamSpec(
            format = JdcrAudioFormat.PCM_16,
            transport = JdcrChunkTransport.BINARY,
            sampleRate = format.sampleRate,
            channels = format.channelCount,
        ))
        try {
            player.open()
            player.play()
            chunks.forEach(player::appendBytes)
            player.endOfStream()
            // PCM 流只有状态，没有可观测的播放位置。只通知真实的 Playing，绝不用时钟估算进度。
            val terminal = player.state.first { state ->
                if (state is StreamState.Playing) onPlaying()
                state is StreamState.Ended || state is StreamState.Error
            }
            return terminal is StreamState.Ended
        } finally {
            player.release()
        }
    }
}

/** Android 与 iOS 使用真实设备采样率和声道数。每次只持有一段，按时长和字节数双重限制。 */
internal class EditorClipSink(private val durationMs: Long) : JdcrAudioSink {
    private val chunks = mutableListOf<ByteArray>()
    private lateinit var format: JdcrPcmFormat
    private var sampleLimit = 0
    private var samples = 0

    override suspend fun onOpen(info: JdcrRecordingInfo) {
        format = info.actualFormat
        val frames = format.sampleRate * durationMs / 1_000
        sampleLimit = minOf(frames * format.channelCount, 1_048_576L).toInt()
    }

    override suspend fun onPcm(frame: JdcrPcmFrame) {
        val count = minOf(sampleLimit - samples, frame.samples.size)
        if (count == 0) return
        val bytes = ByteArray(count * 2)
        for (index in 0 until count) {
            val sample = frame.samples[index].toInt()
            bytes[2 * index] = sample.toByte()
            bytes[2 * index + 1] = (sample shr 8).toByte()
        }
        chunks.add(bytes)
        samples += count
    }

    suspend fun capture(recording: PcmRecording): EditorClip? = withTimeoutOrNull(durationMs + 3_000L) {
        coroutineScope {
            val timer = launch {
                recording.state.first { it is JdcrRecordingState.Recording }
                delay(durationMs)
                recording.stop()
            }
            try {
                recording.runResult().getOrThrow()
            } finally {
                timer.cancel()
            }
        }
        if (samples == 0) return@withTimeoutOrNull null
        val actualMs = samples * 1_000L / format.channelCount / format.sampleRate
        EditorClip(actualMs, format, chunks)
    }
}
