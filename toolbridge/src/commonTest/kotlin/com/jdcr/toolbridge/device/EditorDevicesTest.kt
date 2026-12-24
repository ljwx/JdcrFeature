package com.jdcr.toolbridge.device

import com.jdcr.hybrid.JdcrHybrid
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.core.HybridBackend
import com.jdcr.hybrid.engine.NavigationListener
import com.jdcr.hybrid.engine.WebEngine
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.bridge.KnEditorBindings
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.feature.KnWorkContext
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.session.ToolBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

@OptIn(ExperimentalCoroutinesApi::class)
class EditorDevicesTest {
    private class Feature(override val id: String) : EditorDeviceFeature {
        override val methods = setOf(id)
        var calls = 0
        var stops = 0
        var closes = 0

        override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
            registry.register(id) {
                calls++
                deviceResult()
            }
        }

        override fun stop() { stops++ }
        override fun close() { closes++ }
    }

    private val audio = Feature("recorder.startRecord")
    private val camera = Feature("device.getCameraStatusAsync")
    private val ble = Feature("bluetooth.discover")
    private val features = listOf(audio, camera, ble)
    private val logger = ToolBridgeLogger { _, _, _, _ -> }
    private val bridge by lazy { ToolBridge(JdcrHybrid(HybridBackend(IdleEngine)), logger) }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun devices(confirm: suspend (String) -> Boolean) =
        EditorDevices(audio, camera, { ble }, confirm, logger)

    @Test
    fun beforeReadyDeclineAndAfterCloseCannotStartCapture() = runTest {
        var confirmations = 0
        val devices = devices { ++confirmations > 1 }
        val handlers = ToolBridgeHandlerRegistry.Builder().also(devices::install).build()
        try {
            assertEquals(deviceResult(10000), handlers.dispatch(audio.id, JsonNull))
            devices.attach(bridge)
            assertEquals(deviceResult(), handlers.dispatch(camera.id, JsonNull))
            assertEquals(0, confirmations)
            assertEquals(deviceResult(10000), handlers.dispatch(audio.id, JsonNull))
            assertEquals(0, audio.calls)
            assertEquals(deviceResult(), handlers.dispatch(audio.id, JsonNull))
            devices.close()
            devices.close()
            assertEquals(deviceResult(10000), handlers.dispatch(audio.id, JsonNull))
            assertEquals(2, confirmations)
            assertEquals(1, audio.calls)
            assertTrue(features.all { it.closes == 1 })
        } finally {
            devices.close()
            bridge.destroy()
        }
    }

    @Test
    fun backgroundCancelsConfirmationAndOnlyANewRequestCanStart() = runTest {
        val prompt = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Boolean>()
        val devices = devices { prompt.complete(Unit); answer.await() }
        val handlers = ToolBridgeHandlerRegistry.Builder().also(devices::install).build()
        try {
            devices.attach(bridge)
            val first = async { handlers.dispatch(ble.id, JsonNull) }
            prompt.await()
            assertEquals(deviceResult(10000), handlers.dispatch(audio.id, JsonNull))
            devices.setForeground(false)
            devices.setForeground(false)
            answer.complete(true)
            first.join()
            assertTrue(first.isCancelled)
            assertTrue(features.all { it.stops == 1 && it.calls == 0 })
            assertEquals(deviceResult(10000), handlers.dispatch(ble.id, JsonNull))
            devices.setForeground(true)
            assertEquals(deviceResult(), handlers.dispatch(ble.id, JsonNull))
            assertEquals(1, ble.calls)
        } finally {
            devices.close()
            bridge.destroy()
        }
    }

    @Test
    fun onlyTheDemoRegistersFallbacksAndRealHandlersTakePriority() = runTest {
        val devices = devices { error("占位方法不应申请权限") }
        val notices = mutableListOf<String>()
        val snapshot = buildJsonObject { put("status", 2000) }
        fun build(demo: Boolean) = KnEditorBindings(
            url = "https://tanyue-kn.codemao.cn/editor/",
            startTimeMs = 7,
            devices = devices,
            onExitRequest = { error("不应退出") },
            platformName = "test",
            safeAreaTop = { 3.0 },
            onNotice = { notices += it },
            logger = logger,
            syncValues = mapOf("device.getNetworkState" to snapshot),
            includePlaceholders = demo,
        )
        try {
            val normal = build(false)
            assertTrue(normal.placeholderMethods.isEmpty())
            assertFalse("account.login" in normal.request.allowedMethods.orEmpty())
            val demo = build(true)
            val catalog = ToolJsApiCatalog
            assertEquals(catalog.inboundMethods, demo.request.allowedMethods)
            assertEquals(catalog.inboundMethods, demo.configuration.handlers.methodNames)
            assertEquals(catalog.syncInboundMethods, demo.methods.synchronous)
            assertEquals(catalog.inboundMethods - normal.request.allowedMethods.orEmpty(), demo.placeholderMethods)
            val router = demo.configuration.createRouter()
            for (method in demo.placeholderMethods) {
                assertEquals(ToolBridgeReply.unsupported(method), router.dispatch(method))
            }
            assertTrue(notices.isNotEmpty())
            assertTrue(notices.all { it.endsWith("暂未接入") })
            assertEquals(JsReply.Success(snapshot), router.dispatch("device.getNetworkState"))
            assertEquals(deviceResult(), router.dispatch("dialog.showToast", buildJsonObject { put("text", "送达") }))
            assertEquals("送达", notices.last())
            assertEquals(
                deviceResult(body = buildJsonObject { put("visible", true) }),
                router.dispatch("common.getToolsPageVisible"),
            )
            devices.setForeground(false)
            val before = notices.size
            assertEquals(ToolBridgeReply.unsupported("python.postMessage"), router.dispatch("python.postMessage"))
            assertEquals(before, notices.size)
            assertEquals(
                deviceResult(body = buildJsonObject { put("visible", false) }),
                router.dispatch("common.getToolsPageVisible"),
            )
            assertTrue(features.all { it.calls == 0 })
        } finally {
            devices.close()
        }
    }

    @Test
    fun sessionFilesAndHostDataMatchTheirAdvertisedMethods() = runTest {
        val devices = devices { error("无需授权") }
        val course = buildJsonObject { put("workId", 92) }
        val bindings = KnEditorBindings(
            url = "https://tanyue-kn.codemao.cn/editor/", startTimeMs = 12, devices = devices,
            onExitRequest = {}, platformName = "test", safeAreaTop = { 6.5 }, onNotice = {},
            enableSessionFiles = true, workContext = KnWorkContext(true, course),
        )
        val router = bindings.configuration.createRouter()
        val url = "codemaotools://kn-session/a.txt"
        val file = buildJsonObject { put("url", url); put("data", "demo") }
        try {
            assertEquals(JsReply.Success(JsonPrimitive(6.5)), router.dispatch("events.getSafeAreaTopBarHeight"))
            assertEquals(deviceResult(body = JsonPrimitive(6.5)), router.dispatch("device.getSafeAreaTopBarHeight"))
            assertEquals(deviceResult(body = course), router.dispatch("common.getCourseInfo"))
            assertEquals(deviceResult(body = buildJsonObject { put("newWorkMode", true) }), router.dispatch("common.getNewWorkMode"))
            val directory = bindings.methods.syncValues.getValue("files.getStorageDir")
            assertEquals(JsReply.Success(directory), router.dispatch("files.getStorageDir"))
            assertEquals(JsReply.Success(buildJsonObject { put("status", 2000) }), router.dispatch("files.write", file))
            devices.setForeground(false)
            devices.setForeground(true)
            assertEquals(deviceResult(body = buildJsonObject { put("dataUrl", "demo") }), router.dispatch("files.read", file))
        } finally {
            bindings.close()
        }
        bindings.close()
        assertEquals(JsReply.Success(buildJsonObject { put("status", 5000) }), router.dispatch("files.read", file))
        assertTrue(features.all { it.closes == 1 })
    }

    @Test
    fun clipboardRejectionDoesNotReadAndKeepsWebResponseShape() = runTest {
        val clipboard = Feature("device.readText")
        val prompts = mutableListOf<String>()
        val devices = EditorDevices(audio, camera, { ble }, { prompts += it; false }, logger, system = clipboard)
        val handlers = ToolBridgeHandlerRegistry.Builder().also(devices::install).build()
        val declined = deviceResult(10000, buildJsonObject { put("content", JsonNull) })
        try {
            devices.attach(bridge)
            assertEquals(declined, handlers.dispatch(clipboard.id, JsonNull))
            devices.setForeground(false)
            assertEquals(declined, handlers.dispatch(clipboard.id, JsonNull))
            assertEquals(1, prompts.size)
            assertEquals(0, clipboard.calls)
        } finally {
            devices.close()
            bridge.destroy()
        }
    }

    private object IdleEngine : WebEngine {
        override fun loadUrl(url: String, listener: NavigationListener) = error("Unexpected navigation")
        override fun stopLoading() = Unit
        override fun setActive(active: Boolean) = Unit
        override fun setOnInvalidatedListener(listener: (() -> Unit)?) = Unit
        override fun destroy() = Unit
    }
}
