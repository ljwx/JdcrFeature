package com.jdcr.toolbridge.api

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToolJsApiCatalogTest {
    @Test
    fun catalogHasNoDuplicateFullNames() {
        val flattened = ToolJsApiCatalog.modules.flatMap { module ->
            module.methods.map { "${module.namespace}.$it" }
        }
        assertEquals(19, ToolJsApiCatalog.modules.size)
        assertEquals(168, ToolJsApiCatalog.allMethods.size)
        assertEquals(flattened.size, flattened.toSet().size)
        assertEquals(117, ToolJsApiCatalog.inboundMethods.size)
        assertEquals(52, ToolJsApiCatalog.outboundMethods.size)
        assertEquals(
            ToolJsApiCatalog.allMethods,
            ToolJsApiCatalog.inboundMethods + ToolJsApiCatalog.outboundMethods,
        )
    }

    @Test
    fun mixedNamespacesOnlyAllowNativeCallsForWebHandlers() {
        val catalog = ToolJsApiCatalog
        assertEquals(
            setOf("socketIO.onMessage"),
            catalog.inboundMethods intersect catalog.outboundMethods,
        )
        assertEquals(
            setOf("application.aiCameraAvailable", "application.finish"),
            catalog.inboundMethods.filterTo(mutableSetOf()) { it.startsWith("application.") },
        )
        assertEquals(
            setOf(
                "syncInternal.dispatchHandshake", "socketIO.onMessage",
                "camera.closeDialog",
                "handcamera.onGesture", "handcamera.onGestureV2",
                "handcamera.onPosition", "handcamera.onPositionV2",
                "bcmpet.exit", "bcmpet.chatEvent", "bcmpet.chatEventV2",
                "bcmpet.onHearKeyword", "bcmpet.onHearKeywordTimeout",
                "audioStream.onChatMessage", "audioStream.onPlayerMessage",
            ),
            catalog.outboundMethods.filterNotTo(mutableSetOf()) { it.startsWith("application.") },
        )
        assertEquals(
            setOf("application", "syncInternal", "socketIO", "camera", "handcamera", "bcmpet", "audioStream"),
            catalog.modules.filter { it.direction == ToolJsApiDirection.BOTH }.map { it.namespace }.toSet(),
        )
        assertTrue(catalog.containsInbound("socketIO.onMessage"))
        assertTrue(catalog.containsOutbound("socketIO.onMessage"))
        assertTrue(catalog.containsOutbound("application.onMessage"))
    }

    @Test
    fun applicationCallsBuiltFromEventNamesAreOutboundOnly() {
        val catalog = ToolJsApiCatalog
        val methods = setOf(
            "checkInited", "resetSidebarTaskStatus", "getSidebarButtonStatus", "setSidebarTaskContent",
            "stopSidebarTaskMedia", "getWorkStatus", "resetWorkStatus", "getDeviceInUse",
            "getWorkSnapshot", "setAiTutorStatus",
        )
        methods.forEach { method ->
            assertContains(catalog.outboundMethods, "application.$method")
        }
        assertEquals(setOf("aiCameraAvailable", "finish"), catalog.module("application")?.routerMethods)
    }

    @Test
    fun onlyLegacyCallsWithoutCallbacksUseSynchronousDispatch() {
        val catalog = ToolJsApiCatalog
        assertEquals(
            setOf(
                "application.finish", "application.aiCameraAvailable",
                "events.on", "syncInternal.on",
                "device.getCameraStatus", "device.getNetworkState",
                "files.getBundleDir", "files.getStorageDir",
                "python.postMessage",
            ),
            catalog.syncInboundMethods,
        )
        assertTrue(catalog.inboundMethods.containsAll(catalog.syncInboundMethods))
        val async = catalog.inboundMethods - catalog.syncInboundMethods
        assertEquals(108, async.size)
        assertContains(async, "syncInternal.getCreateStartTime")
        assertContains(async, "events.onAsync")
        assertContains(async, "device.getCameraStatusAsync")
        assertContains(async, "socketIO.onMessage")
        assertContains(async, "python.asyncPostMessage")
    }

    @Test
    fun legacyMethodsRemainInTheInventory() {
        assertContains(ToolJsApiCatalog.allMethods, "files.downloadImageBase64")
        assertContains(ToolJsApiCatalog.allMethods, "recorder.startRecordStream")
        assertContains(ToolJsApiCatalog.allMethods, "application.onPlayerMessage")
        assertContains(ToolJsApiCatalog.inboundMethods, "application.aiCameraAvailable")
        assertContains(ToolJsApiCatalog.outboundMethods, "application.getAiTutorParam")
        assertEquals(
            setOf("postMessage", "asyncPostMessage"),
            ToolJsApiCatalog.routerModules.single { it.namespace == "python" }.routerMethods,
        )
    }
}
