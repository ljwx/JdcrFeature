@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.jdcr.toolbridge.device.camera

import com.jdcr.jdcrcamerabase.IosCamera
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDeviceFeature
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.base64EncodedStringWithOptions
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController

internal fun createEditorCameraFeature(
    presenter: UIViewController,
    permissions: PermissionClient,
): EditorDeviceFeature = EditorCameraFeature(
    requestPermission = { permissions.request(Permission.CAMERA).granted },
    takePicture = { showCamera(presenter) },
)

private suspend fun showCamera(presenter: UIViewController): String? = withContext(Dispatchers.Main.immediate) {
    val parent = checkNotNull(presenter.viewIfLoaded)
    check(parent.window != null)
    val camera = IosCamera()
    val request = currentCoroutineContext().job
    val shutter = CompletableDeferred<Unit>()
    val overlay = CameraOverlay(camera, shutter) { request.cancel() }
    val queue = Dispatchers.Default.limitedParallelism(1)
    try {
        overlay.setFrame(parent.bounds)
        parent.addSubview(overlay)
        withContext(queue) { camera.startResult().getOrThrow() }
        overlay.shutter.enabled = true
        shutter.await()
        overlay.shutter.enabled = false
        val photo = withContext(queue) { camera.captureResult().getOrThrow() }
        if (overlay.window == null) null else photo.smallJpeg()
    } finally {
        overlay.onDetach = null
        shutter.cancel()
        camera.preview.removeFromSuperlayer()
        overlay.removeFromSuperview()
        withContext(NonCancellable + queue) { camera.close() }
    }
}

/** 预览和控件都随宿主尺寸更新，拍摄只由用户按下快门触发。 */
private class CameraOverlay(
    private val camera: IosCamera,
    ready: CompletableDeferred<Unit>,
    onCancel: () -> Unit,
) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    var onDetach: (() -> Unit)? = onCancel
    private val cancel = cameraButton("取消", onCancel)
    val shutter = cameraButton("拍照并返回编辑器") { ready.complete(Unit) }

    init {
        backgroundColor = UIColor.blackColor
        autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        layer.addSublayer(camera.preview)
        shutter.enabled = false
        addSubview(cancel)
        addSubview(shutter)
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window == null) onDetach?.invoke()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val bottom = safeAreaInsets.useContents { bottom }
        bounds.useContents {
            val height = (size.height - bottom - 54.0).coerceAtLeast(0.0)
            camera.preview.frame = CGRectMake(0.0, 0.0, size.width, height)
            cancel.setFrame(CGRectMake(0.0, height, size.width / 3, 54.0))
            shutter.setFrame(CGRectMake(size.width / 3, height, size.width * 2 / 3, 54.0))
        }
    }
}

private fun cameraButton(label: String, click: () -> Unit) = UIButton.buttonWithType(UIButtonTypeSystem).apply {
    setTitle(label, forState = UIControlStateNormal)
    setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
    addAction(UIAction.actionWithHandler { click() }, forControlEvents = UIControlEventTouchUpInside)
}

private fun NSData.smallJpeg(): String {
    val image = checkNotNull(UIImage.imageWithData(this))
    val target = image.size.useContents {
        check(width.isFinite() && height.isFinite() && width > 0 && height > 0)
        val scale = minOf(1.0, PHOTO_MAX_EDGE / maxOf(width, height))
        CGSizeMake(width * scale, height * scale)
    }
    UIGraphicsBeginImageContextWithOptions(target, true, 1.0)
    val bytes = try {
        image.drawInRect(target.useContents { CGRectMake(0.0, 0.0, width, height) })
        val scaled = checkNotNull(UIGraphicsGetImageFromCurrentImageContext())
        checkNotNull(UIImageJPEGRepresentation(scaled, 0.72))
    } finally {
        UIGraphicsEndImageContext()
    }
    check(bytes.length in 1uL..PHOTO_MAX_BYTES.toULong())
    return bytes.base64EncodedStringWithOptions(0uL)
}
