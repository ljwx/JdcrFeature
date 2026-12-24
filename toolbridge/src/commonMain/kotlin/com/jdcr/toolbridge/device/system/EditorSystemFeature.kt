package com.jdcr.toolbridge.device.system

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.EDITOR_FRAME_LIMIT
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.device.deviceResult
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class EditorSettings { APPLICATION, BLUETOOTH, LOCATION }

/** 确认和前后台取消由 EditorDevices 管理，本层不缓存剪贴板内容或跳转地址。 */
internal class EditorSystemFeature(
    private val readText: suspend () -> String?,
    private val writeText: (String) -> Unit,
    private val microphoneGranted: suspend () -> Boolean,
    private val openSettings: suspend (EditorSettings) -> Boolean,
    private val openExternal: suspend (String) -> Boolean,
) : EditorDeviceFeature {
    override val id = "editorSystem"
    override val methods = setOf(READ, WRITE, CHECK, APP_SETTINGS, BLE_SETTINGS, BROWSER)
    private var closed = false

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        for (method in methods) {
            registry.register(method) { payload ->
                if (closed) return@register deviceResult(10000)
                currentCoroutineContext().ensureActive()
                try {
                    val reply = handle(method, payload)
                    currentCoroutineContext().ensureActive()
                    if (closed) deviceResult(10000) else reply
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // 系统异常消息可能包含剪贴板原文或带查询参数的 URL。
                    defaultToolBridgeLogger.warn("editor_system_failed", "method=$method")
                    ToolBridgeReply.failed()
                }
            }
        }
    }

    private suspend fun handle(method: String, payload: JsonElement): JsReply {
        return when (method) {
            READ -> {
                val content = readText()
                if (content != null && content.length > EDITOR_FRAME_LIMIT) return ToolBridgeReply.failed()
                deviceResult(body = buildJsonObject { put("content", content) })
            }
            WRITE -> {
                val text = payload.text() ?: return ToolBridgeReply.invalidPayload()
                if (text.length > EDITOR_FRAME_LIMIT) return ToolBridgeReply.invalidPayload()
                writeText(text)
                deviceResult()
            }
            CHECK -> if (microphoneGranted()) deviceResult() else deviceResult(
                7102, buildJsonObject { put("message", "录音权限被拒绝") },
            )
            APP_SETTINGS -> opened(openSettings(EditorSettings.APPLICATION))
            BLE_SETTINGS -> {
                val target = settingsTarget(payload) ?: return ToolBridgeReply.invalidPayload()
                opened(openSettings(target))
            }
            BROWSER -> {
                val url = externalWebUrl(payload) ?: return ToolBridgeReply.invalidPayload()
                opened(openExternal(url))
            }
            else -> ToolBridgeReply.unsupported(method)
        }
    }

    private fun opened(accepted: Boolean): JsReply =
        if (accepted) deviceResult() else ToolBridgeReply.failed()

    override fun stop() = Unit

    override fun close() {
        closed = true
    }

    private companion object {
        const val READ = "device.readText"
        const val WRITE = "device.writeText"
        const val CHECK = "recorder.checkPermission"
        const val APP_SETTINGS = "recorder.goAppPermissionSettings"
        const val BLE_SETTINGS = "bluetooth.gotoSystemSettings"
        const val BROWSER = "dialog.openWebBrowserWithConfig"
    }
}

private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun settingsTarget(payload: JsonElement): EditorSettings? {
    if (payload == JsonNull) return EditorSettings.APPLICATION
    if (payload !is JsonObject) return null
    val path = payload["path"]
    if (path == null || path == JsonNull) return EditorSettings.APPLICATION
    return when (path.text()) {
        "" -> EditorSettings.APPLICATION
        "bluetooth" -> EditorSettings.BLUETOOTH
        "location" -> EditorSettings.LOCATION
        else -> null
    }
}

// 确认框仅展示即将交给系统的域名。禁止凭证、非默认端口、转义主机和反斜杠等解析歧义。
internal fun externalWebHost(payload: JsonElement): String? = externalWebUrl(payload)?.authority()?.removeSuffix(":443")

private fun String.authority(): String = drop("https://".length).substringBefore('/').substringBefore('?').substringBefore('#')

private val dnsLabel = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")

private fun externalWebUrl(payload: JsonElement): String? {
    val url = (payload as? JsonObject)?.get("url")?.text() ?: return null
    if (!url.startsWith("https://") || url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val host = url.authority().removeSuffix(":443")
    if (host.length !in 3..253) return null
    val labels = host.split('.')
    if (labels.size < 2 || labels.any { !dnsLabel.matches(it) } || !labels.last().all { it.isLetter() }) return null
    if (labels.last().lowercase() in setOf("localhost", "local")) return null
    return url
}
