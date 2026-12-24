package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsCall
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.exception.JsErrorCode
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EditorDsSessionTest {
    private val calls = mutableListOf<JsCall>()
    private val ready = mutableListOf<Result<Unit>>()
    private val replies = mutableListOf<JsReply>()
    private val logs = mutableListOf<String>()
    private val session = EditorDsSession(
        onReady = { ready += it },
        onCall = { calls += it },
        logger = ToolBridgeLogger { _, event, message, _ -> logs += "$event $message" },
    )

    @Test
    fun readinessRequiresRoutedConfigAndOnlyCompletesOnce() {
        session.receive("""{"method":"_dsb.dsinit"}""") {}
        session.receive("""{"method":"syncInternal.on","data":{"name":"SDK_INIT_SUCCESS"}}""") {}
        calls.single().reply!!(JsReply.Success())
        session.receive(CONFIG) {}
        assertTrue(ready.isEmpty())
        calls.last().reply!!(JsReply.Success())
        session.receive(CONFIG) {}
        calls.last().reply!!(JsReply.Failure("3001"))
        assertTrue(ready.single().isSuccess)
    }

    @Test
    fun rejectedConfigKeepsCodeAndCannotBeOverridden() {
        session.receive(CONFIG) {}
        calls.single().reply!!(JsReply.Failure("31615"))
        session.receive(CONFIG) {}
        calls.last().reply!!(JsReply.Success())
        val failure = assertIs<EditorConfigurationException>(ready.single().exceptionOrNull())
        assertEquals("31615", failure.status)
    }

    @Test
    fun onlyAllowedMethodsAndCallbackNamesCanRespond() {
        val sent = mutableListOf<String>()
        session.receive("""{"method":"files.read","data":"secret"}""") { sent += it }
        session.receive("{") { sent += it }
        session.receive("""{"method":"_jdcr.scriptError","data":{"type":"secret","line":1}}""") { sent += it }
        assertTrue(calls.isEmpty())
        assertFalse(logs.any { "secret" in it })
        for (callback in listOf("alert", "dscb1")) {
            session.receive("""{"method":"syncInternal.getCreateStartTime","callback":"$callback"}""") { sent += it }
            if (callback == "alert") {
                assertTrue(calls.isEmpty())
                continue
            }
            calls.single().reply!!(JsReply.Success(Json.parseToJsonElement("""{"status":2000}""")))
        }
        val response = Json.parseToJsonElement(sent.single()).jsonObject
        assertEquals(JsonPrimitive("dscb1"), response["callback"])
        assertEquals(JsonPrimitive("""{"status":2000}"""), response["result"])
    }

    @Test
    fun deviceRequiresExplicitRegistrationAndValidCallbackAndCannotReplyAfterClose() {
        val method = "recorder.canRecord"
        val frame = """{"method":"$method","data":{},"callback":"dscb123"}"""
        val sent = mutableListOf<String>()
        val logger = ToolBridgeLogger { _, event, _, _ -> logs += event }
        val enabled = EditorDsSession({}, { calls += it }, logger, EditorMethods(setOf(method)))
        session.receive(frame) { sent += it }
        enabled.receive(frame.replace(method, "files.addCameraImage")) { sent += it }
        enabled.receive(frame.replace("dscb123", "alert")) { sent += it }
        assertTrue(calls.isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue("dsbridge_missing_callback" in logs)
        enabled.receive(frame) { sent += it }
        val result = Json.parseToJsonElement("""{"status":2000,"body":{"enable":true}}""")
        calls.single().reply!!(JsReply.Success(result))
        val parsed = Json.parseToJsonElement(sent.single()).jsonObject
        assertEquals(JsonPrimitive("dscb123"), parsed["callback"])
        assertEquals(JsonPrimitive(result.toString()), parsed["result"])
        enabled.receive(frame) { sent += it }
        enabled.close()
        calls.last().reply!!(JsReply.Success(result))
        assertEquals(1, sent.size)
    }

    @Test
    fun callbacksAreCorrelatedEvenWhenCancelledOrOutOfOrder() {
        val payload = Json.parseToJsonElement("""{"name":"last_work_change_time"}""")
        val cancel = session.callHandler("application.onMessage", payload, { replies += it }) { raw, _ ->
            val frame = Json.parseToJsonElement(raw).jsonObject
            assertEquals(JsonPrimitive("[$payload]"), frame["data"])
        }
        session.callHandler("syncInternal.dispatchHandshake", JsonNull, { replies += it }) { raw, _ ->
            assertEquals(JsonPrimitive("[]"), Json.parseToJsonElement(raw).jsonObject["data"])
        }
        cancel()
        for (id in listOf(2, 1, 2)) {
            session.receive("""{"method":"_dsb.returnValue","data":{"id":$id,"complete":true,"data":$id}}""") {}
        }
        assertEquals(JsReply.Success(JsonPrimitive(2)), replies.single())
    }

    @Test
    fun failedSendAndClosedDocumentCannotCompleteAgain() {
        session.callHandler("application.onMessage", JsonNull, { replies += it }) { _, failed -> failed() }
        session.callHandler("application.onMessage", JsonNull, { replies += it }) { _, _ -> }
        session.receive(CONFIG) {}
        session.close()
        calls.single().reply!!(JsReply.Success())
        session.receive("""{"method":"_dsb.returnValue","data":{"id":2,"complete":true,"data":2}}""") {}
        session.receive(CONFIG) {}
        assertTrue(ready.isEmpty())
        assertEquals(1, calls.size)
        assertEquals(JsReply.Failure(JsErrorCode.SEND_FAILED), replies.single())
    }

    @Test
    fun oversizedReplyCompletesExactlyOnceWithoutWaitingForTimeout() {
        session.callHandler("application.onMessage", JsonNull, { replies += it }) { _, _ -> }
        session.receive("""{"method":"_jdcr.oversize","data":1}""") {}
        session.receive("""{"method":"_dsb.returnValue","data":{"id":1,"complete":true,"data":1}}""") {}
        assertEquals(JsReply.Failure(JsErrorCode.REPLY_TOO_LARGE), replies.single())
        assertTrue(logs.any { it.contains("dsbridge_frame_too_large") })
    }

    @Test
    fun equalPlaybackRequestsKeepSeparateProgressAndOneFinalReply() = runTest {
        val updates = EditorProgress()
        val sent = mutableListOf<String>()
        val page = EditorDsSession({}, { calls += it }, ToolBridgeLogger { _, _, _, _ -> },
            EditorMethods(setOf("audio.play")), updates)
        for (id in 1..2) {
            page.receive("""{"method":"audio.play","data":{"needProgress":true},"callback":"dscb$id"}""") { sent += it }
        }
        for (call in calls.reversed()) {
            val result = updates.handle(ToolBridgeMethodHandler {
                reportEditorProgress(JsonPrimitive("playing"))
                JsReply.Success(JsonPrimitive("end"))
            }, call.payload)
            call.reply!!(result)
            call.reply!!(result)
        }
        val messages = sent.map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(listOf("dscb2", "dscb2", "dscb1", "dscb1").map(::JsonPrimitive), messages.map { it["callback"] })
        assertEquals(listOf(false, true, false, true).map(::JsonPrimitive), messages.map { it["complete"] })
        page.close()
    }

    @Test
    fun unsupportedAndUnknownNamesStayDistinctAndNoArgumentLeaks() {
        val method = "account.login"
        val page = EditorDsSession({}, { calls += it }, ToolBridgeLogger { _, _, _, _ -> },
            EditorMethods(setOf(method), setOf(method)))
        val sent = mutableListOf<String>()
        page.receive("""{"method":"other.login","callback":"dscb1"}""") { sent += it }
        page.receive("""{"method":"account.login","callback":"dscb2"}""") { sent += it }
        calls.single().reply!!(ToolBridgeReply.unsupported(method))
        assertTrue(sent.single().contains(ToolBridgeErrorCode.UNSUPPORTED))
        assertTrue(sent.single().contains("5000"))
        assertFalse(editorReply(JsReply.Failure("ERR", "secret"), method).contains("secret"))
    }

    private companion object {
        const val CONFIG = """{"method":"syncInternal.on","data":{"name":"CONFIG_SDK","value":{"status":2000}}}"""
    }
}
