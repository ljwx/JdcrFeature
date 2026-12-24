@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.jdcr.toolbridge.device.ble

import com.jdcr.jdcrble.IosBleClient
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.jdcrpermission.PermissionStatus
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import platform.CoreBluetooth.*
import platform.darwin.NSObject

internal fun createEditorBleFeature(
    permissions: PermissionClient,
    onPeripheral: (JsonObject) -> Unit,
): EditorDeviceFeature = EditorBleFeature(IosBleScanner(permissions), onPeripheral)

private class IosBleScanner(private val permissions: PermissionClient) : EditorBleScanner {
    override val requiresSingleService = true
    private var client: IosBleClient? = null

    override suspend fun permissionState(): Int {
        val permission = permissions.request(Permission.BLUETOOTH_SCAN)
        if (permission.after == PermissionStatus.UNAVAILABLE) return 102
        if (!permission.granted) return 107
        // 授权不代表蓝牙开关已打开。只在 JS 主动查询后读取，避免网页加载即触发系统弹窗。
        val state = CompletableDeferred<Int>()
        val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
            override fun centralManagerDidUpdateState(central: CBCentralManager) {
                when (central.state) {
                    CBManagerStatePoweredOn -> state.complete(BLE_READY)
                    CBManagerStatePoweredOff -> state.complete(104)
                    CBManagerStateUnsupported -> state.complete(102)
                    CBManagerStateUnauthorized -> state.complete(107)
                }
            }
        }
        val radio = CBCentralManager(delegate, null, mapOf(CBCentralManagerOptionShowPowerAlertKey to false))
        return try {
            withTimeoutOrNull(2_000) { state.await() } ?: 100
        } finally {
            if (radio.delegate === delegate) radio.delegate = null
        }
    }

    override suspend fun start(services: List<String>): Flow<BlePeripheral> {
        val radio = IosBleClient(
            service = services.single(),
            received = {},
            failure = { defaultToolBridgeLogger.warn("ble_client_error") },
        )
        client = radio
        val ready = withTimeoutOrNull(2_000) { radio.state.first { it != IosBleClient.State.Unavailable } }
        check(ready == IosBleClient.State.Idle)
        radio.scan()
        check(radio.state.value == IosBleClient.State.Scanning)
        return radio.state.combine(radio.devices) { state, devices ->
            devices.takeIf { state == IosBleClient.State.Scanning }
        }.takeWhile { it != null }.transform { devices ->
            // IosBleClient 只公开标识和名称，不伪造信号强度。
            devices?.forEach { (id, name) -> emit(BlePeripheral(id, name, null)) }
        }
    }

    override fun stop() {
        client?.close()
        client = null
    }
}
