package com.jdcr.toolbridge.android

import android.app.AlertDialog
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDevices
import com.jdcr.toolbridge.device.audio.createEditorAudioFeature
import com.jdcr.toolbridge.device.ble.createEditorBleFeature
import com.jdcr.toolbridge.device.camera.createEditorCameraFeature
import com.jdcr.toolbridge.device.dialog.createEditorDialogFeature
import com.jdcr.toolbridge.device.system.createEditorSystemFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** 每轮文档使用一个权限客户端，避免多个设备同时申请系统权限。 */
fun createAndroidEditorDevices(
    activity: ComponentActivity,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): EditorDevices {
    val permissions = PermissionClient(activity)
    return EditorDevices(
        audio = createEditorAudioFeature(activity, permissions),
        camera = createEditorCameraFeature(activity, permissions),
        createBluetooth = { onPeripheral -> createEditorBleFeature(activity, permissions, onPeripheral) },
        confirm = { action -> activity.confirmDeviceAccess(action) },
        system = createEditorSystemFeature(activity, permissions),
        createDialogs = { bridge -> createEditorDialogFeature(activity, bridge) },
        logger = logger,
    )
}

private suspend fun ComponentActivity.confirmDeviceAccess(action: String): Boolean =
    withContext(Dispatchers.Main.immediate) {
        if (isFinishing || isDestroyed || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            return@withContext false
        }
        suspendCancellableCoroutine { continuation ->
            var allowed = false
            val dialog = AlertDialog.Builder(this@confirmDeviceAccess)
                .setTitle("编辑器请求使用设备")
                .setMessage(action)
                .setPositiveButton("允许本次") { _, _ -> allowed = true }
                .setNegativeButton("取消", null)
                .create()
            // 统一由 dismiss 结束等待，按钮、返回键和取消操作不会重复回包。
            dialog.setOnDismissListener {
                if (continuation.isActive) continuation.resume(allowed)
            }
            continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
            if (continuation.isActive) dialog.show()
        }
    }
