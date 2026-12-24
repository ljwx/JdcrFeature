package com.jdcr.toolbridge.device.camera

import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.util.Base64
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.camera.core.ImageProxy
import com.jdcr.jdcrcamerabase.JdcrCameraHelper
import com.jdcr.jdcrcamerabase.JdcrCustomPreviewView
import com.jdcr.jdcrcamerabase.config.JdcrCameraPreviewConfig
import com.jdcr.jdcrcamerabase.config.JdcrCameraStartConfig
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDeviceFeature
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun createEditorCameraFeature(
    activity: ComponentActivity,
    permissions: PermissionClient,
): EditorDeviceFeature = EditorCameraFeature(
    requestPermission = { permissions.request(Permission.CAMERA).granted },
    takePicture = { showCamera(activity) },
)

private suspend fun showCamera(activity: ComponentActivity): String? = withContext(Dispatchers.Main.immediate) {
    check(!activity.isFinishing && !activity.isDestroyed)
    val result = CompletableDeferred<String?>()
    val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar_Fullscreen)
    val preview = JdcrCustomPreviewView(activity, JdcrCameraPreviewConfig(0f, 0f, 0f, 0f))
    val cancel = Button(dialog.context).apply {
        text = "取消"
        setOnClickListener { result.complete(null) }
    }
    val shutter = Button(dialog.context).apply {
        text = "拍照并返回编辑器"
        isEnabled = false
    }
    val controls = LinearLayout(dialog.context).apply {
        addView(cancel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(shutter, LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f))
    }
    dialog.setContentView(LinearLayout(dialog.context).apply {
        orientation = LinearLayout.VERTICAL
        fitsSystemWindows = true
        addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(controls, MATCH_PARENT, WRAP_CONTENT)
    })
    dialog.setOnDismissListener { result.complete(null) }
    val camera = JdcrCameraHelper(activity, activity, preview)
    try {
        dialog.show()
        val back = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)
        check(camera.startAndWait(JdcrCameraStartConfig.Capture.copy(lensFacingBack = back)).getOrThrow())
        shutter.setOnClickListener {
            shutter.isEnabled = false
            try {
                camera.capture { photo ->
                    // CameraX 在相机执行器上回调。退出后到达的图像同样必须归还。
                    photo.mapCatching { image ->
                        image.use { if (result.isActive) it.smallJpeg() else null }
                    }.fold(result::complete, result::completeExceptionally)
                }
            } catch (error: Exception) {
                result.completeExceptionally(error)
            }
        }
        shutter.isEnabled = !result.isCompleted
        result.await()
    } finally {
        result.cancel()
        try {
            camera.onDestroy()
        } finally {
            dialog.dismiss()
        }
    }
}

/** capture 返回 JPEG，先按比例采样，再按拍摄角度重新编码，避免传递原图元数据。 */
private fun ImageProxy.smallJpeg(): String {
    check(format == ImageFormat.JPEG)
    val buffer = planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val options = BitmapFactory.Options().apply {
        inSampleSize = Integer.highestOneBit((maxOf(width, height) / PHOTO_MAX_EDGE).coerceAtLeast(1))
    }
    val source = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    try {
        val scale = (PHOTO_MAX_EDGE.toFloat() / maxOf(source.width, source.height)).coerceAtMost(1f)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postRotate(imageInfo.rotationDegrees.toFloat())
        }
        val oriented = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        try {
            val out = ByteArrayOutputStream()
            check(oriented.compress(Bitmap.CompressFormat.JPEG, 72, out))
            check(out.size() in 1..PHOTO_MAX_BYTES)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (oriented !== source) oriented.recycle()
        }
    } finally {
        source.recycle()
    }
}
