package com.jdcr.toolbridge.device.ble

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.device.deviceResult
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val SCAN_TIMEOUT_MS = 15_000L
internal const val BLE_READY = 106

internal data class BlePeripheral(val id: String, val name: String?, val rssi: Int?)

internal interface EditorBleScanner {
    val requiresSingleService: Boolean get() = false
    suspend fun permissionState(): Int
    suspend fun start(services: List<String>): Flow<BlePeripheral>
    fun stop()
}

/** 每个编辑器独占扫描任务。discover 只确认启动，设备通过 application.onMessage 另行通知。 */
internal class EditorBleFeature(
    private val scanner: EditorBleScanner,
    private val onPeripheral: (JsonObject) -> Unit,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : EditorDeviceFeature {
    override val id = "bluetooth"
    override val methods = setOf(PERMISSION, DISCOVER, STOP)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var scan: Job? = null
    private var generation = 0L
    private var closed = false

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        registry.register(PERMISSION) {
            if (closed) failure("页面已关闭") else deviceResult(body = JsonPrimitive(scanner.permissionState()))
        }
        registry.register(DISCOVER) { discover(it) }
        registry.register(STOP) {
            stop()
            deviceResult()
        }
    }

    private suspend fun discover(payload: JsonElement): JsReply {
        if (closed) return failure("页面已关闭")
        val options = when (payload) {
            JsonNull -> JsonObject(emptyMap())
            is JsonObject -> payload
            else -> return failure("扫描参数应为对象")
        }
        val names = options.strings("localNames") ?: return failure("设备名称格式错误")
        val services = options.strings("services")?.map { normalizedUuid(it) ?: return failure("服务 UUID 格式错误") }
            ?: return failure("服务列表格式错误")
        if (scanner.requiresSingleService && services.size != 1) return failure("iOS 扫描需要填写一个服务 UUID")

        stop()
        val current = generation
        try {
            val state = scanner.permissionState()
            // 权限弹窗或等待无线电就绪期间，用户可能已经停止、重扫或切到后台。
            if (generation != current) return failure("扫描已取消")
            if (state != BLE_READY) return failure("蓝牙未就绪，状态 $state")
            val results = scanner.start(services)
            if (generation != current) return failure("扫描已取消")
            defaultToolBridgeLogger.info("ble_scan_started")
            scan = scope.launch { observe(results, names, current) }
            return deviceResult()
        } catch (cancel: CancellationException) {
            if (generation == current) stop()
            throw cancel
        } catch (error: Exception) {
            if (generation == current) stop()
            defaultToolBridgeLogger.warn("ble_scan_start_failed", error = error)
            return failure("蓝牙扫描启动失败")
        }
    }

    private suspend fun observe(results: Flow<BlePeripheral>, names: List<String>, current: Long) {
        val delivered = mutableSetOf<String>()
        try {
            withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                results.collect { item ->
                    if (generation != current) return@collect
                    if (names.isNotEmpty() && names.none { item.name?.contains(it) == true }) return@collect
                    if (!delivered.add(item.id)) return@collect
                    onPeripheral(buildJsonObject {
                        put("peripheralId", item.id)
                        put("localName", item.name)
                        put("rssi", item.rssi)
                    })
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            defaultToolBridgeLogger.warn("ble_scan_failed", error = error)
        } finally {
            if (current == generation) scanner.stop()
            defaultToolBridgeLogger.info("ble_scan_finished", "count=${delivered.size}")
        }
    }

    override fun stop() {
        generation++
        scan?.cancel()
        scan = null
        scanner.stop()
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
        scope.cancel()
    }

    private companion object {
        const val PERMISSION = "bluetooth.getPermissionState"
        const val DISCOVER = "bluetooth.discover"
        const val STOP = "bluetooth.stopDiscover"
    }
}

private fun failure(message: String) = deviceResult(7160, buildJsonObject { put("message", message) })

private fun JsonObject.strings(key: String): List<String>? {
    val items = get(key) ?: return emptyList()
    if (items == JsonNull) return emptyList()
    if (items !is JsonArray) return null
    return items.mapNotNull { value ->
        if (value == JsonNull) return@mapNotNull null
        if (value !is JsonPrimitive || !value.isString) return null
        value.content.trim().takeIf { it.isNotEmpty() }
    }.distinct()
}

// CBUUID 不接受任意字符串，先校验完整 UUID 及 BLE 16/32 位短格式。
private val uuidPattern = Regex("[0-9a-f]{4}|[0-9a-f]{8}|[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
private fun normalizedUuid(raw: String): String? {
    val value = raw.lowercase()
    if (!uuidPattern.matches(value)) return null
    return if (value.length == 36) value else value.padStart(8, '0') + "-0000-1000-8000-00805f9b34fb"
}
