@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.device.system

import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.jdcrpermission.PermissionStatus
import com.jdcr.toolbridge.device.EditorDeviceFeature
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSURL
import platform.UIKit.*

internal fun createEditorSystemFeature(permissions: PermissionClient): EditorDeviceFeature = EditorSystemFeature(
    readText = { UIPasteboard.generalPasteboard.string },
    writeText = { text -> UIPasteboard.generalPasteboard.string = text },
    microphoneGranted = { permissions.status(Permission.MICROPHONE) == PermissionStatus.GRANTED },
    // iOS 只使用公开的应用设置入口，不使用系统蓝牙或定位设置的私有 URL。
    openSettings = { permissions.openSettings() },
    openExternal = { address ->
        val url = NSURL.URLWithString(address)
        if (url == null) false else suspendCancellableCoroutine { continuation ->
            UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>()) { accepted ->
                if (continuation.isActive) continuation.resume(accepted)
            }
        }
    },
)
