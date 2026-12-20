package com.jdcr.streamchat

import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.config.JdcrPcmFormat
import com.jdcr.jdcraudiorecord.data.JdcrPcmFrame
import com.jdcr.jdcraudiorecord.data.JdcrRecordingInfo
import com.jdcr.jdcraudiorecord.exception.JdcrAudioRecordException.SinkFailed
import com.jdcr.jdcraudiorecord.recordTo
import com.jdcr.jdcraudiorecord.state.JdcrRecordingState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class StreamChatManagerTest {
    private val events = mutableListOf<String>()
    private val format = JdcrPcmFormat()
    private val info = JdcrRecordingInfo(format, format, 0, 0, 0)
    private val sent = CompletableDeferred<Unit>()
    private val source = PcmSource { sink ->
        try {
            flow {
                emit(shortArrayOf(1))
                sent.complete(Unit)
                awaitCancellation()
            }.recordTo(info, sink)
        } finally {
            events += "released"
        }
    }

    private open inner class Sender : StreamChatTransport {
        override suspend fun open(format: JdcrPcmFormat) {
            assertEquals(this@StreamChatManagerTest.format, format)
            events += "open"
        }

        override suspend fun sendAudio(frame: JdcrPcmFrame) {
            events += "audio-${frame.sequence}"
        }

        override suspend fun sendText(text: String) {
            events += text
        }

        override suspend fun close(cause: Throwable?) {
            events += "close"
        }
    }

    @Test fun duplicateStartAndLateTextAreRejected() = runTest {
        val session = StreamChatManager(source, Sender())
        val result = async { session.start() }
        sent.await()
        assertTrue(session.state.value is JdcrRecordingState.Recording)
        assertTrue(runCatching { session.start() }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { session.sendText(" ") }.exceptionOrNull() is IllegalArgumentException)
        session.sendText("hello")
        session.stopAndAwait()
        session.stopAndAwait()
        assertTrue(result.await().isSuccess)
        assertEquals(JdcrRecordingState.Stopped, session.state.value)
        assertTrue(runCatching { session.sendText("late") }.exceptionOrNull() is IllegalStateException)
        assertEquals(listOf("open", "audio-0", "hello", "close", "released"), events)
    }

    @Test fun audioFailureEndsSessionAndReleasesDevice() = runTest {
        val failure = IllegalStateException("send")
        val sender = object : Sender() {
            override suspend fun sendAudio(frame: JdcrPcmFrame) { throw failure }
        }
        val session = StreamChatManager(source, sender)
        val error = session.start().exceptionOrNull() as SinkFailed
        assertSame(failure, error.cause)
        assertSame(error, (session.state.value as JdcrRecordingState.Failed).cause)
        assertEquals(listOf("open", "close", "released"), events)
    }

    @Test fun leavingPageCancelsInFlightAudioAndClosesOnce() = runTest {
        val writing = CompletableDeferred<Unit>()
        val sender = object : Sender() {
            override suspend fun sendAudio(frame: JdcrPcmFrame) {
                writing.complete(Unit)
                awaitCancellation()
            }
        }
        val session = StreamChatManager(source, sender)
        val page = launch { session.start() }
        writing.await()
        page.cancelAndJoin()
        assertTrue(page.isCancelled)
        assertEquals(listOf("open", "close", "released"), events)
    }

    @Test fun stopWaitsForTextBeforeClosingTransport() = runTest {
        val writing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val sender = object : Sender() {
            override suspend fun sendText(text: String) {
                writing.complete(Unit)
                release.await()
                super.sendText(text)
            }
        }
        val session = StreamChatManager(source, sender)
        val result = async { session.start() }
        sent.await()
        launch { session.sendText("hello") }
        writing.await()
        session.stop()
        yield()
        assertFalse(result.isCompleted)
        release.complete(Unit)
        session.stopAndAwait()
        assertTrue(result.await().isSuccess)
        assertEquals(listOf("open", "audio-0", "hello", "close", "released"), events)
    }

    @Test fun missingPermissionFailsBeforeTransportOpens() = runTest {
        val failure = SecurityException("denied")
        val session = StreamChatManager(PcmSource { throw failure }, Sender())
        val error = session.start().exceptionOrNull()
        // 协程恢复堆栈时可能复制异常，原始异常仍须可追溯。
        assertTrue(error is SecurityException)
        assertEquals(failure.message, error?.message)
        assertTrue(generateSequence(error) { it.cause }.any { it === failure })
        assertTrue(session.state.value is JdcrRecordingState.Failed)
        assertTrue(events.isEmpty())
    }
}
