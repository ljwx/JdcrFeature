package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsReply
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ToolBridgeErrorCode {
    const val UNSUPPORTED = "TOOL_BRIDGE_UNSUPPORTED"
    const val INVALID_PAYLOAD = "TOOL_BRIDGE_INVALID_PAYLOAD"
    const val HANDLER_FAILED = "TOOL_BRIDGE_HANDLER_FAILED"
}

object ToolBridgeReply {
    fun success(value: JsonElement = JsonNull): JsReply = JsReply.Success(value)

    fun unsupported(method: String): JsReply = JsReply.Failure(
        code = ToolBridgeErrorCode.UNSUPPORTED,
        message = "当前平台尚未接入 $method",
    )

    fun invalidPayload(message: String? = null): JsReply = JsReply.Failure(
        code = ToolBridgeErrorCode.INVALID_PAYLOAD,
        message = message ?: "JS 参数格式不正确",
    )

    fun failed(message: String? = null): JsReply = JsReply.Failure(
        code = ToolBridgeErrorCode.HANDLER_FAILED,
        message = message ?: "JS 方法执行失败",
    )

    fun boolean(value: Boolean): JsReply = success(buildJsonObject { put("value", value) })
}
