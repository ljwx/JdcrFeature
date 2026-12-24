package com.jdcr.toolbridge.feature

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** 编辑器事件由每次安装的注册表独立处理，宿主决定如何响应退出请求。 */
public class EditorEventsFeature(
    private val startTimeMs: Long,
    private val onExitRequest: () -> Unit,
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
    private val onCameraAvailability: (Boolean) -> Unit = {},
) : ToolBridgeFeature {
    override val id: String = "editorEvents"

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        registry.register(CAMERA_AVAILABLE) { payload ->
            val available = ((payload as? JsonObject)?.get("available") as? JsonPrimitive)?.booleanOrNull
                ?: return@register invalidEvent(CAMERA_AVAILABLE, "available")
            logger.info("editor_camera_support", "available=$available")
            onCameraAvailability(available)
            acknowledgement
        }
        for (method in listOf(EVENTS_ON, EVENTS_ON_ASYNC)) {
            registry.register(method) { payload ->
                if (payload !is JsonObject) return@register invalidEvent(method)
                val value = payload["value"] as? JsonObject
                val event = (payload["name"] as? JsonPrimitive)?.content?.takeIf { it in eventNames } ?: "other"
                val button = (value?.get("button") as? JsonPrimitive)?.content?.takeIf { it in buttons }
                logger.debug("editor_event", "name=$event button=${button ?: "other"}")
                if (value != null && value["type"] == JsonPrimitive("BUTTON") && value["button"] == JsonPrimitive("EXIT")) {
                    logger.info("editor_exit_requested")
                    onExitRequest()
                }
                acknowledgement
            }
        }
        registry.register(SYNC_ON) { payload ->
            if (payload !is JsonObject) return@register invalidEvent(SYNC_ON)
            val name = payload["name"] as? JsonPrimitive
            if (name == null || !name.isString || name.content.isBlank()) return@register invalidEvent(SYNC_ON)
            when (name.content) {
                CONFIG_SDK -> configurationReply(payload)
                "SDK_INIT_SUCCESS" -> acknowledgement.also { logger.info("editor_sdk_initialized") }
                else -> acknowledgement
            }
        }

        // 旧 SDK 在首次读取后清空时间戳。后续回包中 Gson 会省略值为 null 的字段。
        val lock = Mutex()
        var pendingTime: Long? = startTimeMs
        registry.register(GET_CREATE_START_TIME) {
            val timestamp = lock.withLock { pendingTime.also { pendingTime = null } }
            logger.debug("editor_create_start_time", "available=${timestamp != null}")
            ToolBridgeReply.success(buildJsonObject {
                put("status", SUCCESS)
                putJsonObject("body") { timestamp?.let { put("timestamp", it) } }
            })
        }
    }

    private fun configurationReply(payload: JsonObject): JsReply {
        val value = payload["value"] as? JsonObject
        val status = (value?.get("status") as? JsonPrimitive)?.intOrNull
            ?: return invalidEvent(SYNC_ON, "CONFIG_SDK.value.status")
        if (status != SUCCESS) {
            logger.warn("editor_config_failed", "status=$status")
            return JsReply.Failure(code = status.toString(), message = "编辑器初始化失败")
        }
        logger.info("editor_config_success", "status=$status")
        return acknowledgement
    }

    private fun invalidEvent(method: String, field: String = "event"): JsReply {
        logger.warn("editor_event_invalid", "method=$method field=$field")
        return ToolBridgeReply.invalidPayload()
    }

    companion object {
        private val eventNames = setOf("UI", "WORK", "CLICK", "SIDEBAR_BUTTON_CLICK", "SIDEBAR_BUTTON_STATE_CHANGE")
        private val buttons = setOf("EXIT", "PLAY", "STOP", "SAVE", "SHARE", "RUN")
        private const val CAMERA_AVAILABLE = "application.aiCameraAvailable"
        private const val EVENTS_ON_ASYNC = "events.onAsync"
        private const val EVENTS_ON = "events.on"
        private const val SYNC_ON = "syncInternal.on"
        private const val GET_CREATE_START_TIME = "syncInternal.getCreateStartTime"
        private const val CONFIG_SDK = "CONFIG_SDK"
        private const val SUCCESS = 2000
        private val acknowledgement = ToolBridgeReply.success(buildJsonObject { put("status", SUCCESS) })

        val methods = setOf(EVENTS_ON, EVENTS_ON_ASYNC, SYNC_ON, CAMERA_AVAILABLE, GET_CREATE_START_TIME)

        internal fun isConfiguration(method: String, payload: JsonElement): Boolean =
            method == SYNC_ON && (payload as? JsonObject)?.get("name") == JsonPrimitive(CONFIG_SDK)
    }
}
