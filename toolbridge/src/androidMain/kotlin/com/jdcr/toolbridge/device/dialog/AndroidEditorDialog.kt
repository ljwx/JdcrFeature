package com.jdcr.toolbridge.device.dialog

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.session.ToolBridge

internal fun createEditorDialogFeature(
    activity: ComponentActivity,
    bridge: () -> ToolBridge?,
): EditorDeviceFeature = editorDialogFeature(bridge) { state ->
    if (activity.isFinishing || activity.isDestroyed ||
        !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    ) return@editorDialogFeature null

    val dialog = ComponentDialog(activity, android.R.style.Theme_Material_Light_NoActionBar)
    dialog.setCanceledOnTouchOutside(false)
    dialog.onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = state.cancel()
    })
    dialog.setOnCancelListener { state.cancel() }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.setContentView(ComposeView(dialog.context).apply { setContent { EditorDialogContent(state) } })
    dialog.show()
    return@editorDialogFeature { dialog.dismiss() }
}
