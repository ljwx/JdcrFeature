package com.jdcr.toolbridge.device.audio

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.config.JdcrPcmFormat
import com.jdcr.jdcraudiorecord.data.JdcrPcmFrame
import com.jdcr.jdcraudiorecord.data.JdcrRecordingInfo
import com.jdcr.toolbridge.bridge.EditorProgress
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EditorAudioFeatureTest {
    private val opened = CompletableDeferred<Unit>()
    private val playing = CompletableDeferred<Unit>()
    private var granted = true
    private var waitForStop = false
    private var failBeforePlaying = false
    private var emitPlaying = true
    private lateinit var notifyPlaying: suspend () -> Unit
    private val progress = mutableListOf<JsonElement>()
    private var emptyRecording = false
    private var released = 0
    private val source = PcmSource { sink ->
        val format = JdcrPcmFormat(48_000, singleChannel = false)
        sink.onOpen(JdcrRecordingInfo(JdcrPcmFormat(), format, 0, 0, 0))
        try {
            // 100 ms 静音数据，只验证硬件格式和帧数，不触碰平台设备。
            if (!emptyRecording) sink.onPcm(JdcrPcmFrame(ShortArray(9_600), 0, 0, 0))
            opened.complete(Unit)
            awaitCancellation()
        } finally {
            sink.onClose(null)
            released++
        }
    }
    private val feature = EditorAudioFeature({ granted }, source) { _, onPlaying ->
        notifyPlaying = onPlaying
        if (failBeforePlaying) return@EditorAudioFeature false
        if (emitPlaying) repeat(2) { onPlaying() }
        playing.complete(Unit)
        if (waitForStop) awaitCancellation()
        true
    }
    private val registry = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()

    @Test
    fun autoStopUsesActualFormatAndOnlyPlaysCurrentRecording() = runTest {
        val first = call("recorder.startRecord", """{"duration":50}""").getValue("body").jsonObject
        assertEquals(JsonPrimitive(50), first["duration"])
        assertEquals(JsonPrimitive("record"), first["type"])
        val url = first.getValue("url").jsonPrimitive.content
        assertEquals(1, playbackStatus(url))
        assertEquals(2, playbackStatus("file:///external"))
        assertEquals(2, playbackStatus("https://example.org/other"))
        call("recorder.startRecord", """{"duration":100}""")
        assertEquals(2, playbackStatus(url))
        assertEquals(2, released)
    }

    @Test
    fun knRecordAcceptsModeAndNoArgumentsAndOnlyReplacesClipOnSuccess() = runTest {
        val method = "recorder.startRecordAutoCheckPermission"
        assertTrue(method in feature.methods)
        assertEquals(JsonPrimitive(7106), call(method, """{"mode":"bad"}""")["status"])
        granted = false
        assertEquals(JsonPrimitive(7102), call(method, """{"mode":2}""")["status"])
        assertTrue(!opened.isCompleted)
        granted = true
        val body = call(method, """{"mode":2}""").getValue("body").jsonObject
        assertEquals(JsonPrimitive("record"), body["type"])
        assertEquals(JsonPrimitive(100), body["duration"])
        assertTrue("cdnUrl" !in body)
        val url = body.getValue("url").jsonPrimitive.content
        assertTrue(url.startsWith("jdcr-record://"))
        emptyRecording = true
        assertEquals(JsonPrimitive(7107), call(method, "null")["status"])
        assertEquals(1, playbackStatus(url))
        emptyRecording = false
        assertEquals(JsonPrimitive(2000), call(method, "null")["status"])
        assertEquals(2, playbackStatus(url))
        assertEquals(3, released)
    }

    @Test
    fun requestedProgressReportsPlayingOnceThenReturnsOriginalTerminalResult() = runTest {
        val url = call("recorder.startRecord").getValue("body").jsonObject.getValue("url").jsonPrimitive.content
        val args = """{"id":"preview","url":"$url","needProgress":true}"""
        assertEquals(1, playbackStatus(url))
        assertTrue(progress.isEmpty())
        failBeforePlaying = true
        assertEquals(JsonPrimitive(2), call("audio.play", args).getValue("body").jsonObject["status"])
        assertTrue(progress.isEmpty())
        failBeforePlaying = false
        val result = call("audio.play", args)
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"id":"preview","status":0,"progress":0}}"""),
            progress.single(),
        )
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"id":"preview","status":1,"progress":1}}"""),
            result,
        )
    }

    @Test
    fun cancellingBeforePlayingRejectsLateNotifications() = runTest {
        val url = call("recorder.startRecord").getValue("body").jsonObject.getValue("url").jsonPrimitive.content
        waitForStop = true
        emitPlaying = false
        val playback = async { call("audio.play", """{"id":"preview","url":"$url","needProgress":true}""") }
        playing.await()
        playback.cancelAndJoin()
        notifyPlaying()
        feature.close()
        notifyPlaying()
        assertTrue(playback.isCancelled)
        assertTrue(progress.isEmpty())
    }

    @Test
    fun deniedOrInvalidRecordingNeverOpensMicrophone() = runTest {
        assertEquals(JsonPrimitive(7106), call("recorder.startRecord", """{"duration":0}""")["status"])
        granted = false
        for (method in listOf("recorder.getPermission", "recorder.getPermissionWithoutRejectDialog", "recorder.startRecord")) {
            assertEquals(JsonPrimitive(7102), call(method)["status"])
        }
        assertTrue(!opened.isCompleted)
    }

    @Test
    fun stopCompletesHeldRecordingReplyAndPreventsOverlappingCapture() = runTest {
        val recording = async { call("recorder.startRecord") }
        opened.await()
        assertEquals(JsonPrimitive(false), call("recorder.canRecord")["body"]!!.jsonObject["enable"])
        assertEquals(JsonPrimitive(7100), call("recorder.startRecord")["status"])
        assertEquals(JsonPrimitive(2000), call("recorder.stopRecord")["status"])
        assertEquals(JsonPrimitive(100), recording.await().getValue("body").jsonObject["duration"])
        assertEquals(1, released)
    }

    @Test
    fun playbackStopsByIdAndCloseRevokesRecording() = runTest {
        val url = call("recorder.startRecord").getValue("body").jsonObject.getValue("url").jsonPrimitive.content
        waitForStop = true
        val playback = async { playbackStatus(url) }
        playing.await()
        call("audio.stop", """{"id":"other"}""")
        assertTrue(playback.isActive)
        call("audio.stop", """{"id":"preview"}""")
        assertEquals(2, playback.await())
        feature.close()
        assertEquals(2, playbackStatus(url))
        assertEquals(JsonPrimitive(false), call("recorder.canRecord")["body"]!!.jsonObject["enable"])
    }

    @Test
    fun outerCancellationReleasesCaptureAndAllowsRetry() = runTest {
        val recording = async { call("recorder.startRecord") }
        opened.await()
        recording.cancelAndJoin()
        assertTrue(recording.isCancelled)
        assertEquals(1, released)
        assertEquals(JsonPrimitive(2000), call("recorder.startRecord")["status"])
        assertEquals(2, released)
    }

    private suspend fun playbackStatus(url: String): Int =
        call("audio.play", """{"id":"preview","url":"$url"}""")
            .getValue("body").jsonObject.getValue("status").jsonPrimitive.content.toInt()

    private suspend fun call(method: String, payload: String = "{}"): JsonObject {
        val args = Json.parseToJsonElement(payload)
        val callbacks = EditorProgress()
        val remove = callbacks.listen(args) { progress += it }
        try {
            return (callbacks.handle(registry.handler(method), args) as JsReply.Success).value.jsonObject
        } finally {
            remove()
        }
    }
}
