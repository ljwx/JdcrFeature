package com.jdcr.toolbridge.device.system

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.EDITOR_FRAME_LIMIT
import com.jdcr.toolbridge.bridge.ToolBridgeErrorCode
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.device.deviceResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class EditorSystemFeatureTest {
    private var text: String? = null
    private var readError: Exception? = null
    private var granted = false
    private var checks = 0
    private var accepted = true
    private val destinations = mutableListOf<EditorSettings>()
    private val pages = mutableListOf<String>()
    private val feature = EditorSystemFeature(
        readText = {
            readError?.let { throw it }
            text
        },
        writeText = { text = it },
        microphoneGranted = { checks++; granted },
        openSettings = { destinations += it; accepted },
        openExternal = { pages += it; accepted },
    )
    private val registry = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()

    @Test
    fun clipboardPreservesTextAndRejectsNonStringsWithoutOverwriting() = runTest {
        assertEquals(feature.methods, registry.methodNames)
        assertEquals(deviceResult(body = buildJsonObject { put("content", JsonNull) }), call("device.readText"))
        val value = JsonPrimitive(" KN\n文本 ")
        assertEquals(deviceResult(), call("device.writeText", value))
        for (invalid in listOf(JsonNull, JsonPrimitive(1), buildJsonObject { put("content", value) })) {
            assertFailure(ToolBridgeErrorCode.INVALID_PAYLOAD, call("device.writeText", invalid))
        }
        assertEquals(deviceResult(body = buildJsonObject { put("content", value) }), call("device.readText"))
        assertEquals(deviceResult(), call("device.writeText", JsonPrimitive("")))
        assertEquals("", text)
    }

    @Test
    fun clipboardFailureOrCancellationDoesNotLeakDataAndCanRetry() = runTest {
        text = "x".repeat(EDITOR_FRAME_LIMIT + 1)
        assertFailure(ToolBridgeErrorCode.HANDLER_FAILED, call("device.readText"))
        readError = IllegalStateException("sensitive-data")
        val failed = call("device.readText")
        assertFailure(ToolBridgeErrorCode.HANDLER_FAILED, failed)
        assertTrue("sensitive-data" !in failed.toString())
        readError = CancellationException()
        assertFailsWith<CancellationException> { call("device.readText") }
        readError = null
        text = "retry"
        assertEquals(deviceResult(body = buildJsonObject { put("content", "retry") }), call("device.readText"))
    }

    @Test
    fun microphoneCheckReadsFreshPermissionAndNeverOpensSettings() = runTest {
        assertEquals(deviceResult(7102, buildJsonObject { put("message", "录音权限被拒绝") }), call("recorder.checkPermission"))
        granted = true
        assertEquals(deviceResult(), call("recorder.checkPermission"))
        assertEquals(2, checks)
        assertTrue(destinations.isEmpty())
        assertTrue(pages.isEmpty())
    }

    @Test
    fun settingsChooseOnlySupportedDestinationsAndReportRefusal() = runTest {
        assertEquals(deviceResult(), call("recorder.goAppPermissionSettings"))
        val method = "bluetooth.gotoSystemSettings"
        for (target in listOf("", "bluetooth", "location")) {
            assertEquals(deviceResult(), call(method, buildJsonObject { put("path", target) }))
        }
        assertFailure(ToolBridgeErrorCode.INVALID_PAYLOAD, call(method, buildJsonObject { put("path", "other") }))
        assertEquals(
            listOf(EditorSettings.APPLICATION, EditorSettings.APPLICATION, EditorSettings.BLUETOOTH, EditorSettings.LOCATION),
            destinations,
        )
        accepted = false
        assertFailure(ToolBridgeErrorCode.HANDLER_FAILED, call("recorder.goAppPermissionSettings"))
        assertEquals(0, checks)
    }

    @Test
    fun browserChecksTheSameDestinationShownForConfirmation() = runTest {
        val method = "dialog.openWebBrowserWithConfig"
        val guide = "https://codemao-guide.yuque.com/bfiekm/il4lsi/ios_close?singleDoc#"
        val payload = buildJsonObject { put("url", guide) }
        assertEquals("codemao-guide.yuque.com", externalWebHost(payload))
        assertEquals(deviceResult(), call(method, payload))
        for (bad in listOf(
            "http://example.com", "javascript:void(0)", "file:///path", "https://example.com@other.com",
            "https://example.com:8080", "https://example.com\\@other.com", "https://example.com\n",
            "https://127.0.0.1", "https://localhost", "https://%65xample.com", "https:///path",
        )) {
            val invalid = buildJsonObject { put("url", bad) }
            assertNull(externalWebHost(invalid))
            assertFailure(ToolBridgeErrorCode.INVALID_PAYLOAD, call(method, invalid))
        }
        assertEquals(listOf(guide), pages)
        accepted = false
        assertFailure(ToolBridgeErrorCode.HANDLER_FAILED, call(method, payload))
    }

    @Test
    fun stopAllowsTheNextRequestButClosePreventsNewSideEffects() = runTest {
        feature.stop()
        assertEquals(deviceResult(), call("device.writeText", JsonPrimitive("first")))
        feature.close()
        assertEquals(deviceResult(10000), call("device.writeText", JsonPrimitive("second")))
        assertEquals("first", text)
        assertEquals(deviceResult(10000), call("recorder.goAppPermissionSettings"))
        assertTrue(destinations.isEmpty())
    }

    private fun assertFailure(code: String, reply: JsReply) {
        assertEquals(code, assertIs<JsReply.Failure>(reply).code)
    }

    private suspend fun call(name: String, data: JsonElement = JsonNull) = registry.dispatch(name, data)
}
