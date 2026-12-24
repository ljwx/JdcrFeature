package com.jdcr.toolbridge.device.camera

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.device.deviceResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EditorCameraFeatureTest {
    private val actor = buildJsonObject { put("type", "actor") }
    private val closed = buildJsonObject { put("type", "close") }

    private fun EditorCameraFeature.handlers() = ToolBridgeHandlerRegistry.Builder().also(::install).build()

    @Test
    fun checksDoNotOpenCameraAndDenialDoesNotCapture() = runTest {
        var requests = 0
        var captures = 0
        val camera = EditorCameraFeature({ requests++; false }, { captures++; null })
        val handlers = camera.handlers()
        assertEquals(camera.methods, setOf("device.getCameraPermission", "device.getCameraStatusAsync", "files.addCameraImage"))
        assertEquals(deviceResult(body = buildJsonObject {
            put("enable", true)
            put("reason", "")
        }), handlers.dispatch("device.getCameraStatusAsync", JsonNull))
        assertIs<JsReply.Failure>(handlers.dispatch("files.addCameraImage", JsonNull))
        assertEquals(0, requests)
        val denied = deviceResult(7151, buildJsonObject { put("message", "摄像头权限被拒绝") })
        assertEquals(denied, handlers.dispatch("device.getCameraPermission", JsonNull))
        assertEquals(deviceResult(7151, closed), handlers.dispatch("files.addCameraImage", actor))
        assertEquals(2, requests)
        assertEquals(0, captures)
    }

    @Test
    fun cancelFailureAndRetryKeepTheRequestedType() = runTest {
        var attempt = 0
        val handlers = EditorCameraFeature({ true }) {
            when (++attempt) {
                1 -> null
                2 -> error("camera unavailable")
                else -> "YWJj"
            }
        }.handlers()
        assertEquals(deviceResult(), handlers.dispatch("device.getCameraPermission", JsonNull))
        assertEquals(deviceResult(10000, closed), handlers.dispatch("files.addCameraImage", actor))
        assertEquals(deviceResult(7152, closed), handlers.dispatch("files.addCameraImage", actor))
        val scene = buildJsonObject { put("type", "scene") }
        assertEquals(deviceResult(body = buildJsonObject {
            put("type", "scene")
            put("url", "data:image/jpeg;base64,YWJj")
        }), handlers.dispatch("files.addCameraImage", scene))
    }

    @Test
    fun concurrentCaptureIsRejectedAndStopReleasesBeforeRetry() = runTest {
        val started = CompletableDeferred<Unit>()
        var released = false
        val camera = EditorCameraFeature({ true }) {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                released = true
            }
        }
        val handlers = camera.handlers()
        val first = async { handlers.dispatch("files.addCameraImage", actor) }
        started.await()
        assertEquals(deviceResult(7152, closed), handlers.dispatch("files.addCameraImage", actor))
        assertEquals(deviceResult(body = buildJsonObject {
            put("enable", false)
            put("reason", "")
        }), handlers.dispatch("device.getCameraStatusAsync", JsonNull))
        camera.stop()
        assertEquals(deviceResult(10000, closed), first.await())
        assertTrue(released)
        assertEquals(deviceResult(), handlers.dispatch("device.getCameraPermission", JsonNull))
        camera.close()
        assertEquals(deviceResult(7152, closed), handlers.dispatch("files.addCameraImage", actor))
    }

    @Test
    fun cancellingTheDocumentDoesNotConvertCancellationToAReply() = runTest {
        val started = CompletableDeferred<Unit>()
        var completed = false
        val handlers = EditorCameraFeature({ true }) {
            started.complete(Unit)
            awaitCancellation()
        }.handlers()
        val job = async {
            handlers.dispatch("files.addCameraImage", actor)
            completed = true
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled && !completed)
    }
}
