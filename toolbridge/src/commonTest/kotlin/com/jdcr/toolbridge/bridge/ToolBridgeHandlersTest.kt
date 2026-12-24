package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.safeToolBridgeUrlLabel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToolBridgeHandlersTest {
    @Test
    fun urlLogLabelDropsQueryAndFragment() {
        assertEquals(
            "https://example.com/editor/",
            safeToolBridgeUrlLabel("https://user:password@example.com/editor/?signature=secret#stage"),
        )
    }

    @Test
    fun dispatchLogsMethodAndFailureCodeWithoutPayload() = runTest {
        val events = mutableListOf<String>()
        val logger = ToolBridgeLogger { _, event, message, _ ->
            events += "$event ${message.orEmpty()}"
        }

        val reply = ToolBridgeHandlerRegistry.empty()
            .createRouter(logger = logger)
            .dispatch("device.getNetworkState", JsonNull)

        assertEquals(ToolBridgeReply.unsupported("device.getNetworkState"), reply)
        assertContains(events, "js_api_dispatch_start method=device.getNetworkState payload=null")
        assertContains(events, "js_api_unsupported method=device.getNetworkState")
    }

    @Test
    fun dispatchLogsTimeoutAndKeepsHybridTimeoutCode() = runTest {
        val events = mutableListOf<String>()
        val logger = ToolBridgeLogger { _, event, message, _ ->
            events += "$event ${message.orEmpty()}"
        }
        val registry = ToolBridgeHandlerRegistry.Builder()
            .register("device", "getNetworkState") {
                delay(100)
                ToolBridgeReply.success(JsonPrimitive("late"))
            }
            .build()

        val reply = registry.createRouter(timeoutMs = 10, logger = logger)
            .dispatch("device.getNetworkState", JsonNull)

        assertEquals(JsReply.Failure("50001", "JS方法回复超时"), reply)
        assertContains(events, "js_api_dispatch_timeout method=device.getNetworkState timeoutMs=10")
        assertTrue(events.none { "js_api_dispatch_cancelled" in it })
    }

    @Test
    fun everyInboundMethodIsRoutableAndUnimplementedIsExplicit() = runTest {
        val router = ToolBridgeHandlerRegistry.empty().createRouter()
        val reply = router.dispatch("device.getNetworkState", JsonNull)
        assertEquals(
            JsReply.Failure(ToolBridgeErrorCode.UNSUPPORTED, "当前平台尚未接入 device.getNetworkState"),
            reply,
        )
    }

    @Test
    fun injectedHandlerReceivesJsonWithoutAndroidTypes() = runTest {
        val registry = ToolBridgeHandlerRegistry.Builder()
            .register("device", "getNetworkState") { payload ->
                assertEquals(JsonPrimitive("request"), payload)
                ToolBridgeReply.success(JsonPrimitive("wifi"))
            }
            .build()
        val reply = registry.createRouter().dispatch("device.getNetworkState", JsonPrimitive("request"))
        assertEquals(JsReply.Success(JsonPrimitive("wifi")), reply)
    }

    @Test
    fun handlerExceptionReturnsStableFailureAndReportsIt() = runTest {
        var reported: Throwable? = null
        val registry = ToolBridgeHandlerRegistry.Builder()
            .register("device", "getNetworkState") { error("synthetic handler failure") }
            .build()

        val reply = registry.createRouter(onHandlerError = { reported = it })
            .dispatch("device.getNetworkState", JsonNull)

        assertEquals(
            JsReply.Failure(ToolBridgeErrorCode.HANDLER_FAILED, "JS 方法执行失败"),
            reply,
        )
        assertTrue(reported is IllegalStateException)
    }

    @Test
    fun cancellationIsPropagatedFromHandler() = runTest {
        val registry = ToolBridgeHandlerRegistry.Builder()
            .register("device", "getNetworkState") {
                throw kotlinx.coroutines.CancellationException("cancelled")
            }
            .build()

        val cancellation = runCatching {
            registry.createRouter().dispatch("device.getNetworkState", JsonNull)
        }.exceptionOrNull()

        assertTrue(cancellation is kotlinx.coroutines.CancellationException)
    }
}
