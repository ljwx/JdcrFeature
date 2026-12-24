package com.jdcr.toolbridge.device.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.jdcrpermission.PermissionStatus
import com.jdcr.toolbridge.device.EditorDeviceFeature
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal fun createEditorSystemFeature(
    activity: ComponentActivity,
    permissions: PermissionClient,
): EditorDeviceFeature = EditorSystemFeature(
    readText = {
        // 确认框刚关闭时 Activity 可能尚未恢复焦点，此时 Android 可能向调用方隐藏剪贴板。
        val focused = withTimeoutOrNull(1_500L) {
            while (!activity.hasWindowFocus()) {
                check(!activity.isFinishing && !activity.isDestroyed)
                delay(16)
            }
            true
        }
        check(focused == true)
        val clip = activity.clipboard().primaryClip
        if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
    },
    writeText = { text ->
        activity.clipboard().setPrimaryClip(ClipData.newPlainText(null, text))
    },
    microphoneGranted = { permissions.status(Permission.MICROPHONE) == PermissionStatus.GRANTED },
    openSettings = { target ->
        when (target) {
            EditorSettings.APPLICATION -> permissions.openSettings()
            EditorSettings.BLUETOOTH -> activity.launchExternal(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            EditorSettings.LOCATION -> activity.launchExternal(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    },
    openExternal = { url ->
        activity.launchExternal(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    },
)

private fun ComponentActivity.clipboard(): ClipboardManager =
    getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

private fun ComponentActivity.launchExternal(intent: Intent): Boolean {
    if (isFinishing || isDestroyed) return false
    startActivity(intent)
    return true
}
