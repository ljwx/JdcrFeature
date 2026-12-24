package com.jdcr.toolbridge.feature

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.bridge.ToolBridgeErrorCode
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EditorEventsFeatureTest {
    private val logs = mutableListOf<String>()
    private var exits = 0
    private val support = mutableListOf<Boolean>()
    private val feature = EditorEventsFeature(
        startTimeMs = 1_700_000_000_123L,
        onExitRequest = { exits++ },
        onCameraAvailability = { support += it },
        logger = ToolBridgeLogger { _, event, message, _ -> logs += "$event $message" },
    )
    private val registry = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()
    private val acknowledgement = JsReply.Success(Json.parseToJsonElement("""{"status":2000}"""))

    @Test
    fun onlyInstalledMethodsAreAdvertised() {
        val expected = setOf("application.aiCameraAvailable", "events.on", "events.onAsync", "syncInternal.on", "syncInternal.getCreateStartTime")
        assertEquals(expected, EditorEventsFeature.methods)
        assertEquals(expected, ToolJsApiCatalog.inboundMethods.filterTo(mutableSetOf(), registry::contains))
    }

    @Test
    fun sdkInitIsAcknowledgedButOnlyInternalConfigSignalsReadiness() = runTest {
        val init = Json.parseToJsonElement("""{"name":"SDK_INIT_SUCCESS"}""")
        val config = Json.parseToJsonElement("""{"name":"CONFIG_SDK","value":{"status":2000}}""")
        assertFalse(EditorEventsFeature.isConfiguration("syncInternal.on", init))
        assertFalse(EditorEventsFeature.isConfiguration("events.on", config))
        assertTrue(EditorEventsFeature.isConfiguration("syncInternal.on", config))
        assertEquals(acknowledgement, registry.dispatch("syncInternal.on", init))
        assertEquals(acknowledgement, registry.dispatch("syncInternal.on", config))
    }

    @Test
    fun configurationFailurePreservesStatusWithoutLoggingWebContent() = runTest {
        val config = Json.parseToJsonElement(
            """{"name":"CONFIG_SDK","value":{"status":3001,"message":"secret"}}""",
        )
        val reply = assertIs<JsReply.Failure>(registry.dispatch("syncInternal.on", config))
        assertEquals("3001", reply.code)
        assertTrue(logs.any { "editor_config_failed" in it && "3001" in it })
        assertFalse(logs.any { "secret" in it })
        assertFalse("secret" in reply.message.orEmpty())
    }

    @Test
    fun missingConfigurationStatusAndMalformedEventsFail() = runTest {
        val config = Json.parseToJsonElement("""{"name":"CONFIG_SDK","value":{}}""")
        assertTrue(EditorEventsFeature.isConfiguration("syncInternal.on", config))
        val failure = assertIs<JsReply.Failure>(registry.dispatch("syncInternal.on", config))
        assertEquals(ToolBridgeErrorCode.INVALID_PAYLOAD, failure.code)
        assertIs<JsReply.Failure>(registry.dispatch("events.on", JsonNull))
        assertIs<JsReply.Failure>(registry.dispatch("syncInternal.on", JsonNull))
        assertEquals(0, exits)
    }

    @Test
    fun cameraReportOnlyAcceptsAvailabilityAndDoesNotRequestExit() = runTest {
        val name = "application.aiCameraAvailable"
        assertEquals(acknowledgement, registry.dispatch(name, Json.parseToJsonElement("""{"available":false}""")))
        assertIs<JsReply.Failure>(registry.dispatch(name, JsonNull))
        assertEquals(listOf(false), support)
        assertEquals(0, exits)
    }

    @Test
    fun onlyExitButtonRequestsExit() = runTest {
        val exit = Json.parseToJsonElement("""{"name":"CLICK","value":{"type":"BUTTON","button":"EXIT"}}""")
        val play = Json.parseToJsonElement("""{"name":"CLICK","value":{"type":"BUTTON","button":"PLAY"}}""")
        assertEquals(acknowledgement, registry.dispatch("events.on", play))
        assertEquals(acknowledgement, registry.dispatch("syncInternal.on", exit))
        assertEquals(0, exits)
        assertEquals(acknowledgement, registry.dispatch("events.on", exit))
        assertEquals(1, exits)
        assertEquals(acknowledgement, registry.dispatch("events.onAsync", exit))
        assertEquals(2, exits)
        assertIs<JsReply.Failure>(registry.dispatch("events.onAsync", JsonNull))
    }

    @Test
    fun createTimeIsConsumedOncePerRegistration() = runTest {
        val method = "syncInternal.getCreateStartTime"
        val first = JsReply.Success(Json.parseToJsonElement("""{"status":2000,"body":{"timestamp":1700000000123}}"""))
        val consumed = JsReply.Success(Json.parseToJsonElement("""{"status":2000,"body":{}}"""))
        assertEquals(first, registry.dispatch(method, JsonNull))
        assertEquals(consumed, registry.dispatch(method, JsonNull))
        val next = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()
        assertEquals(first, next.dispatch(method, JsonNull))
    }
}
