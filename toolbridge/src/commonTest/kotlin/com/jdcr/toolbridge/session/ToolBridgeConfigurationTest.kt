package com.jdcr.toolbridge.session

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ToolBridgeConfigurationTest {
    @Test
    fun featureCanBeComposedWithExistingHandlers() = runTest {
        val existing = ToolBridgeHandlerRegistry.Builder()
            .register("device", "getNetworkState") { ToolBridgeReply.success(JsonPrimitive("existing")) }
            .build()
        val configuration = ToolBridgeConfiguration(
            handlers = existing,
            features = listOf(object : ToolBridgeFeature {
                override val id: String = "files"

                override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
                    registry.register("files", "fileExists") { ToolBridgeReply.success(JsonPrimitive(true)) }
                }
            }),
        )

        val router = configuration.createRouter()
        assertEquals(
            JsReply.Success(JsonPrimitive("existing")),
            router.dispatch("device.getNetworkState", JsonNull),
        )
        assertEquals(
            JsReply.Success(JsonPrimitive(true)),
            router.dispatch("files.fileExists", JsonNull),
        )
    }

    @Test
    fun duplicateFeatureIdsAreRejected() {
        val feature = object : ToolBridgeFeature {
            override val id: String = "device"
            override fun install(registry: ToolBridgeHandlerRegistry.Builder) = Unit
        }

        assertFailsWith<IllegalStateException> {
            ToolBridgeConfiguration(features = listOf(feature, feature))
        }
    }
}
