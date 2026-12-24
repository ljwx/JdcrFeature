package com.jdcr.toolbridge.device.camera

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.device.deviceResult
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val PHOTO_MAX_EDGE = 480
internal const val PHOTO_MAX_BYTES = 160 * 1024

/** 跟随编辑器的 UI 线程。一次只处理一项授权或拍照，关闭文档时取消所属预览。 */
internal class EditorCameraFeature(
    private val requestPermission: suspend () -> Boolean,
    private val takePicture: suspend () -> String?,
) : EditorDeviceFeature {
    override val id = "camera"
    override val methods = setOf(PERMISSION, STATUS, ADD_IMAGE)
    private var pending: Deferred<JsReply>? = null
    private var closed = false

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        registry.register(STATUS) {
            // 旧协议询问宿主占用，不在这里触发授权或开启相机。
            deviceResult(body = buildJsonObject {
                put("enable", !closed && pending == null)
                put("reason", "")
            })
        }
        registry.register(PERMISSION) { withCameraPermission(PERMISSION) { deviceResult() } }
        registry.register(ADD_IMAGE) { payload ->
            val type = ((payload as? JsonObject)?.get("type") as? JsonPrimitive)?.content
            if (type != "actor" && type != "scene") {
                return@register ToolBridgeReply.invalidPayload("相机素材类型应为 actor 或 scene")
            }
            withCameraPermission(ADD_IMAGE) {
                defaultToolBridgeLogger.info("editor_camera_preview_start")
                val jpeg = try {
                    takePicture()
                } finally {
                    defaultToolBridgeLogger.info("editor_camera_preview_end")
                } ?: return@withCameraPermission cameraClosed(CANCELLED)
                deviceResult(body = buildJsonObject {
                    put("type", type)
                    put("url", "data:image/jpeg;base64,$jpeg")
                })
            }
        }
    }

    private suspend fun withCameraPermission(method: String, action: suspend () -> JsReply): JsReply = supervisorScope {
        if (closed || pending != null) return@supervisorScope cameraClosed(START_FAILED)
        val request = async(start = CoroutineStart.LAZY) {
            if (!requestPermission()) {
                if (method == ADD_IMAGE) return@async cameraClosed(DENIED)
                return@async deviceResult(DENIED, buildJsonObject { put("message", "摄像头权限被拒绝") })
            }
            currentCoroutineContext().ensureActive()
            action()
        }
        pending = request
        try {
            request.await()
        } catch (cancel: CancellationException) {
            // 页面主动停止可回取消码，调用方取消或文档超时必须沿原协程继续传播。
            currentCoroutineContext().ensureActive()
            cameraClosed(CANCELLED)
        } catch (failure: Exception) {
            defaultToolBridgeLogger.warn("editor_camera_failed", "method=$method", failure)
            cameraClosed(START_FAILED)
        } finally {
            pending = null
        }
    }

    override fun stop() {
        pending?.cancel()
    }

    override fun close() {
        closed = true
        stop()
    }

    private fun cameraClosed(status: Int) =
        deviceResult(status, buildJsonObject { put("type", "close") })

    private companion object {
        const val PERMISSION = "device.getCameraPermission"
        const val STATUS = "device.getCameraStatusAsync"
        const val ADD_IMAGE = "files.addCameraImage"
        const val DENIED = 7151
        const val START_FAILED = 7152
        const val CANCELLED = 10000
    }
}
