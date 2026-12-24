package com.jdcr.toolbridge.device.ble

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.device.deviceResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EditorBleFeatureTest {
    private class Scanner : EditorBleScanner {
        override var requiresSingleService = false
        var state = BLE_READY
        var permissionPending: CompletableDeferred<Unit>? = null
        var failStart = false
        var services = emptyList<String>()
        val scans = mutableListOf<MutableSharedFlow<BlePeripheral>>()
        var active = false

        override suspend fun permissionState(): Int {
            permissionPending?.await()
            return state
        }

        override suspend fun start(services: List<String>): MutableSharedFlow<BlePeripheral> {
            active = true
            check(!failStart) { "private failure" }
            this.services = services
            return MutableSharedFlow<BlePeripheral>().also { scans += it }
        }

        override fun stop() {
            active = false
        }
    }

    private class Fixture(scope: TestScope) {
        val scanner = Scanner()
        val events = mutableListOf<JsonObject>()
        val feature = EditorBleFeature(scanner, { events += it }, StandardTestDispatcher(scope.testScheduler))
        val registry = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()

        suspend fun discover(options: String = "{}") =
            registry.dispatch("bluetooth.discover", Json.parseToJsonElement(options))

        fun assertFailed(result: JsReply) {
            val response = assertIs<JsReply.Success>(result).value.jsonObject
            assertEquals(JsonPrimitive(7160), response["status"])
            assertTrue("message" in response.getValue("body").jsonObject)
            assertFalse("private failure" in response.toString())
        }
    }

    @Test
    fun permissionAndScanErrorsCanBeRetried() = runTest {
        val f = Fixture(this)
        f.scanner.state = 107
        assertEquals(deviceResult(body = JsonPrimitive(107)), f.registry.dispatch("bluetooth.getPermissionState", JsonNull))
        f.assertFailed(f.discover())
        assertTrue(f.scanner.scans.isEmpty())
        f.scanner.state = BLE_READY
        f.scanner.failStart = true
        f.assertFailed(f.discover())
        assertFalse(f.scanner.active)
        f.scanner.failStart = false
        assertEquals(deviceResult(), f.discover())
        f.feature.close()
        assertFalse(f.scanner.active)
        f.assertFailed(f.discover())
    }

    @Test
    fun serviceAndNameFiltersAreValidatedBeforeStarting() = runTest {
        val f = Fixture(this)
        f.scanner.requiresSingleService = true
        f.assertFailed(f.discover())
        f.assertFailed(f.discover("""{"services":["bad-uuid"]}"""))
        f.assertFailed(f.discover("""{"services":["180D"],"localNames":[1]}"""))
        assertTrue(f.scanner.scans.isEmpty())
        assertEquals(deviceResult(), f.discover("""{"services":["180D"],"localNames":["Bot"]}"""))
        assertEquals(listOf("0000180d-0000-1000-8000-00805f9b34fb"), f.scanner.services)
        runCurrent()
        val results = f.scanner.scans.single()
        results.emit(BlePeripheral("1", "other", -60))
        results.emit(BlePeripheral("2", "Bot", null))
        results.emit(BlePeripheral("2", "Bot", null))
        runCurrent()
        assertEquals(Json.parseToJsonElement("""{"peripheralId":"2","localName":"Bot","rssi":null}"""), f.events.single())
        f.feature.close()
    }

    @Test
    fun stopAndTimeoutDiscardLateScanResultsAndAllowRestart() = runTest {
        val f = Fixture(this)
        assertEquals(deviceResult(), f.discover())
        runCurrent()
        val first = f.scanner.scans.single()
        assertEquals(deviceResult(), f.registry.dispatch("bluetooth.stopDiscover", JsonNull))
        assertFalse(f.scanner.active)
        assertEquals(deviceResult(), f.discover())
        runCurrent()
        first.emit(BlePeripheral("stale", "old", -50))
        f.scanner.scans.last().emit(BlePeripheral("new", "robot", -72))
        runCurrent()
        assertEquals(JsonPrimitive(-72), f.events.single()["rssi"])
        advanceTimeBy(SCAN_TIMEOUT_MS)
        runCurrent()
        assertFalse(f.scanner.active)
        f.feature.close()
    }

    @Test
    fun stopWhileRequestingPermissionPreventsLateStart() = runTest {
        val f = Fixture(this)
        val pending = CompletableDeferred<Unit>()
        f.scanner.permissionPending = pending
        val request = async { f.discover() }
        runCurrent()
        f.feature.stop()
        pending.complete(Unit)
        f.assertFailed(request.await())
        assertTrue(f.scanner.scans.isEmpty())
        f.feature.close()
    }
}
