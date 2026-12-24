@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.ios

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
import kotlinx.cinterop.objcPtr
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.UIKit.*
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

fun createIosEditorDevices(
    presenter: UIViewController,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): EditorDevices {
    val permissions = PermissionClient()
    return EditorDevices(
        audio = createEditorAudioFeature(permissions),
        camera = createEditorCameraFeature(presenter, permissions),
        createBluetooth = { notify -> createEditorBleFeature(permissions, notify) },
        confirm = { action -> presenter.confirmAccess(action) },
        system = createEditorSystemFeature(permissions),
        createDialogs = { bridge -> createEditorDialogFeature(presenter, bridge) },
        logger = logger,
    )
}

private suspend fun UIViewController.confirmAccess(action: String): Boolean {
    if (viewIfLoaded?.window == null || presentedViewController != null) return false
    return suspendCancellableCoroutine { pending ->
        val dialog = UIAlertController.alertControllerWithTitle(
            "编辑器请求使用设备", action, UIAlertControllerStyleAlert,
        )
        dialog.addAction(UIAlertAction.actionWithTitle("取消", UIAlertActionStyleCancel) {
            if (pending.isActive) pending.resume(false)
        })
        dialog.addAction(UIAlertAction.actionWithTitle("允许本次", UIAlertActionStyleDefault) {
            if (pending.isActive) pending.resume(true)
        })
        pending.invokeOnCancellation {
            dispatch_async(dispatch_get_main_queue()) {
                if (presentedViewController?.objcPtr() == dialog.objcPtr()) {
                    dialog.dismissViewControllerAnimated(false, null)
                }
            }
        }
        presentViewController(dialog, animated = true, completion = null)
    }
}
