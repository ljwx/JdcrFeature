package com.jdcr.toolbridge.device

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.EditorProgress
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.system.externalWebHost
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.session.ToolBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** 设备实例仅属于一轮编辑器。stop 可恢复，close 是终态。 */
internal interface EditorDeviceFeature : ToolBridgeFeature {
    val methods: Set<String>
    fun stop()
    fun close()
}

internal fun deviceResult(status: Int = 2000, body: JsonElement = JsonNull): JsReply =
    ToolBridgeReply.success(buildJsonObject {
        put("status", status)
        put("body", body)
    })

/** 所有调用都从本轮文档的 UI 线程进入。平台只负责系统权限、资源和用户确认。 */
class EditorDevices internal constructor(
    audio: EditorDeviceFeature,
    camera: EditorDeviceFeature,
    createBluetooth: ((JsonObject) -> Unit) -> EditorDeviceFeature,
    private val confirm: suspend (String) -> Boolean,
    private val logger: ToolBridgeLogger,
    system: EditorDeviceFeature? = null,
    createDialogs: ((() -> ToolBridge?) -> EditorDeviceFeature)? = null,
) : ToolBridgeFeature {
    override val id = "editorDevices"
    private val features = listOfNotNull(
        audio, camera, createBluetooth(::onPeripheral), system, createDialogs?.invoke { bridge },
    )
    val methods: Set<String> = features.flatMapTo(linkedSetOf()) { it.methods }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableSetOf<Job>()
    private var bridge: ToolBridge? = null
    private var foreground = true
    private var closed = false
    private var confirming = false
    internal val isForeground: Boolean get() = foreground && !closed
    internal val progress = EditorProgress()

    fun attach(bridge: ToolBridge) {
        check(!closed)
        this.bridge = bridge
    }

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        for (feature in features) {
            val installed = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()
            check(installed.methodNames == feature.methods) { "设备方法与实际注册不一致 ${feature.id}" }
            installed.methodNames.forEach { method ->
                val handler = installed.handler(method)
                registry.register(method) { payload ->
                    if (closed || !foreground || bridge == null) return@register declined(method)
                    coroutineScope {
                        val job = coroutineContext.job
                        running.add(job)
                        try {
                            val action = confirmationFor(method, payload)
                            if (action != null && !confirmed(action)) {
                                logger.warn("device_declined", "method=$method")
                                return@coroutineScope declined(method)
                            }
                            ensureActive()
                            val result = progress.handle(handler, payload)
                            val value = (result as? JsReply.Success)?.value as? JsonObject
                            val status = (value?.get("status") as? JsonPrimitive)?.intOrNull
                            logger.info("device_result", "method=$method status=$status")
                            result
                        } finally {
                            running.remove(job)
                        }
                    }
                }
            }
        }
    }

    private suspend fun confirmed(action: String): Boolean {
        if (confirming) return false
        confirming = true
        return try {
            confirm(action)
        } finally {
            confirming = false
        }
    }

    private fun onPeripheral(peripheral: JsonObject) {
        val current = bridge ?: return
        if (closed || !foreground) return
        current.emitEvent("jdcr.peripheral")
        scope.launch {
            try {
                current.callJavaScript("application.onMessage", buildJsonObject {
                    put("name", "peripheral")
                    put("payload", peripheral)
                })
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                logger.error("device_peripheral_failed", error = error)
            }
        }
    }

    fun setForeground(value: Boolean) {
        if (closed || foreground == value) return
        foreground = value
        if (!value) release(closing = false)
    }

    fun close() {
        if (closed) return
        closed = true
        bridge = null
        release(closing = true)
    }

    private fun release(closing: Boolean) {
        progress.clear()
        running.toList().forEach { it.cancel() }
        if (closing) scope.cancel() else scope.coroutineContext.cancelChildren()
        features.forEach {
            try {
                if (closing) it.close() else it.stop()
            } catch (error: Exception) {
                logger.error("device_release_failed", "feature=${it.id}", error)
            }
        }
        logger.info(if (closing) "devices_closed" else "devices_stopped")
    }
}

// KN 读取剪贴板后直接访问 body.content，用户拒绝时也保留可读的空对象。
private fun declined(method: String) = if (method == "device.readText") {
    deviceResult(10000, buildJsonObject { put("content", JsonNull) })
} else deviceResult(10000)

// 不合规的外链由处理器直接拒绝，避免将未经校验的地址展示给用户。
private fun confirmationFor(method: String, payload: JsonElement): String? = when (method) {
    "device.readText" -> "读取系统剪贴板中的文字，并将内容交给本页"
    "device.writeText" -> "用本页提供的文字覆盖系统剪贴板"
    "recorder.goAppPermissionSettings" -> "打开本应用的权限设置"
    "bluetooth.gotoSystemSettings" -> "打开系统设置以检查蓝牙、定位或应用权限"
    "dialog.openWebBrowserWithConfig" -> externalWebHost(payload)?.let { "交给系统打开 https://$it 的网页" }
    "bluetooth.getPermissionState" -> "检查蓝牙权限及开关状态"
    "bluetooth.discover" -> "扫描附近的蓝牙设备，并将扫描结果提供给本页"
    "recorder.getPermission", "recorder.getPermissionWithoutRejectDialog" -> "申请麦克风权限"
    "recorder.startRecord", "recorder.startRecordAutoCheckPermission" ->
        "使用麦克风录音，最长 5 秒，仅供当前页面会话回放，暂不支持上传素材"
    "device.getCameraPermission" -> "申请相机权限"
    "files.addCameraImage" -> "打开相机预览，拍摄后将照片交给本页"
    else -> null
}
