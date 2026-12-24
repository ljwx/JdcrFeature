package com.jdcr.toolbridge.device.ble

import android.annotation.SuppressLint
import android.content.Context
import androidx.activity.ComponentActivity
import com.jdcr.jdcrble.JdcrBleHelper
import com.jdcr.jdcrble.config.JdcrBleScanConfig
import com.jdcr.jdcrble.config.JdcrLocationConfig
import com.jdcr.jdcrble.state.JdcrBleAvailableState
import com.jdcr.jdcrble.state.JdcrBleScanResult
import com.jdcr.jdcrble.util.JdcrBlePermissionUtils
import com.jdcr.jdcrble.util.JdcrBleUtils
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDeviceFeature
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transform
import kotlinx.serialization.json.JsonObject

internal fun createEditorBleFeature(
    activity: ComponentActivity,
    permissions: PermissionClient,
    onPeripheral: (JsonObject) -> Unit,
): EditorDeviceFeature = EditorBleFeature(AndroidBleScanner(activity.applicationContext, permissions), onPeripheral)

private class AndroidBleScanner(
    private val context: Context,
    private val permissions: PermissionClient,
) : EditorBleScanner {
    private var helper: JdcrBleHelper? = null

    override suspend fun permissionState(): Int {
        val location = JdcrLocationConfig()
        if (JdcrBleUtils.getBleAvailableState(context, location) is JdcrBleAvailableState.MissPermission) {
            permissions.request(listOf(Permission.BLUETOOTH_SCAN, Permission.BLUETOOTH_CONNECT))
        }
        return when (val state = JdcrBleUtils.getBleAvailableState(context, location)) {
            JdcrBleAvailableState.BleUnSupport -> 102
            is JdcrBleAvailableState.MissPermission ->
                if (JdcrBlePermissionUtils.isMissLocationPermission(state.permission)) 103 else 107
            JdcrBleAvailableState.BleDisable -> 104
            JdcrBleAvailableState.LocationDisable -> 105
            JdcrBleAvailableState.Ready -> BLE_READY
        }
    }

    @SuppressLint("MissingPermission") // permissionState 先确认扫描与连接权限，流收集中权限撤销由会话统一收尾。
    override suspend fun start(services: List<String>): Flow<BlePeripheral> {
        val radio = JdcrBleHelper(context)
        helper = radio
        radio.init()
        val config = JdcrBleScanConfig(timeoutFinish = SCAN_TIMEOUT_MS)
        if (services.isNotEmpty()) {
            config.scanFilters = services.flatMap { JdcrBleScanConfig.getUUIDFilter(UUID.fromString(it)) }
        }
        return radio.startScan(config).getOrThrow()
            .takeWhile { it !is JdcrBleScanResult.Finish }
            .transform { event ->
                when (event) {
                    is JdcrBleScanResult.Failure -> error("BLE 扫描失败")
                    is JdcrBleScanResult.ScanningList -> event.results.forEach { item ->
                        emit(BlePeripheral(item.result.device.address, item.deviceName, item.result.rssi))
                    }
                    else -> Unit
                }
            }
    }

    override fun stop() {
        val radio = helper ?: return
        helper = null
        try {
            radio.stopScan()
        } finally {
            radio.release()
        }
    }
}
