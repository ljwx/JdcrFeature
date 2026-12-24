@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.device.dialog

import androidx.compose.ui.window.ComposeUIViewController
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.session.ToolBridge
import kotlinx.cinterop.objcPtr
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController

internal fun createEditorDialogFeature(
    presenter: UIViewController,
    bridge: () -> ToolBridge?,
): EditorDeviceFeature = editorDialogFeature(bridge) { state ->
    if (presenter.viewIfLoaded?.window == null || presenter.presentedViewController != null) {
        return@editorDialogFeature null
    }
    val controller = ComposeUIViewController { EditorDialogContent(state) }
    controller.modalPresentationStyle = UIModalPresentationFullScreen
    presenter.presentViewController(controller, animated = false, completion = null)
    return@editorDialogFeature {
        if (presenter.presentedViewController?.objcPtr() == controller.objcPtr()) {
            controller.dismissViewControllerAnimated(false, null)
        }
    }
}
