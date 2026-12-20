package com.jdcr.streamchat

import com.jdcr.jdcraudiorecord.PcmRecording
import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.config.JdcrPcmFormat
import com.jdcr.jdcraudiorecord.data.JdcrPcmFrame
import com.jdcr.jdcraudiorecord.data.JdcrRecordingInfo
import com.jdcr.jdcraudiorecord.sink.JdcrAudioSink
import com.jdcr.jdcraudiorecord.state.JdcrRecordingState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 按调用顺序发送。实现应支持取消、限制 I/O 时长，并在部分打开后也能关闭。 */
interface StreamChatTransport {
    suspend fun open(format: JdcrPcmFormat)
    suspend fun sendAudio(frame: JdcrPcmFrame)
    suspend fun sendText(text: String)
    suspend fun close(cause: Throwable?)
}

/** 一次会话。使用麦克风的宿主必须先取得 RECORD_AUDIO，再提供采集源。 */
class StreamChatManager(source: PcmSource, private val transport: StreamChatTransport) {
    private val outgoing = Mutex()
    private val output = object : JdcrAudioSink {
        override suspend fun onOpen(info: JdcrRecordingInfo) =
            outgoing.withLock { transport.open(info.actualFormat) }

        override suspend fun onPcm(frame: JdcrPcmFrame) =
            outgoing.withLock { transport.sendAudio(frame) }

        override suspend fun onClose(cause: Throwable?) =
            outgoing.withLock { transport.close(cause) }
    }
    private val recording = PcmRecording(source, listOf(output))
    val state = recording.state

    /** 在调用协程中运行至采集端和传输端清理完毕。取消随调用协程传播。 */
    suspend fun start(): Result<Unit> = recording.runResult()

    /** 文本只在录音中发送，错误交给本次调用者处理。 */
    suspend fun sendText(text: String) {
        require(text.isNotBlank()) { "不能发送空白文本" }
        outgoing.withLock {
            check(state.value is JdcrRecordingState.Recording) { "会话未就绪或已停止" }
            transport.sendText(text)
        }
    }

    fun stop() = recording.stop()

    suspend fun stopAndAwait() = recording.stopAndAwait()
}
