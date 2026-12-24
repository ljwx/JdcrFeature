package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsCall
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.exception.JsErrorCode
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.feature.EditorEventsFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

class EditorConfigurationException(val status: String) : IllegalStateException("CONFIG_SDK $status")

/** 一轮文档的 DSBridge 消息。全部从 UI 线程进入，超时和协程取消归 DsBridgeTransport 管理。 */
internal class EditorDsSession(
    private val onReady: (Result<Unit>) -> Unit,
    private val onCall: (JsCall) -> Unit,
    private val logger: ToolBridgeLogger,
    val methods: EditorMethods = EditorMethods(),
    private val progress: EditorProgress? = null,
) {
    private val pending = mutableMapOf<Int, (JsReply) -> Unit>()
    private var serial = 0
    private var closed = false
    private var configured = false

    fun receive(raw: String?, respond: (String) -> Unit) {
        if (closed) return
        val frame = decodeFrame(raw) ?: return logger.warn("dsbridge_invalid_frame")
        val method = frame.text("method") ?: return logger.warn("dsbridge_invalid_method")
        val data = frame["data"] ?: JsonNull
        when (method) {
            "_dsb.dsinit" -> logger.debug("dsbridge_initialized")
            "_dsb.returnValue" -> completeCall(data)
            "_jdcr.oversize" -> {
                val id = (data as? JsonPrimitive)?.intOrNull
                logger.warn("dsbridge_frame_too_large", "replyId=$id")
                if (id != null) pending.remove(id)?.invoke(JsReply.Failure(JsErrorCode.REPLY_TOO_LARGE))
            }
            "_jdcr.scriptError" -> logScriptError(data)
            "_jdcr.missing" -> {
                val name = (data as? JsonPrimitive)?.content?.takeIf(ToolJsApiCatalog::containsInbound)
                logger.warn("dsbridge_method_unavailable", "method=${name ?: "unregistered"}")
            }
            in methods.names -> {
                val callback = frame.text("callback")?.takeIf { CALLBACK.matches(it) }
                if (method in methods.asynchronous && callback == null && method !in methods.placeholders) {
                    logger.warn("dsbridge_missing_callback", "method=$method")
                    return
                }
                var finished = false
                fun send(body: String, complete: Boolean) {
                    if (callback == null || closed) return
                    respond(buildJsonObject {
                        put("callback", callback)
                        put("result", body)
                        put("complete", complete)
                    }.toString())
                }
                val stopProgress = if (method == "audio.play" && callback != null) {
                    progress?.listen(data) { if (!finished) send(it.toString(), false) }
                } else null
                onCall(JsCall(method, data) { reply ->
                    if (closed || finished) return@JsCall
                    finished = true
                    stopProgress?.invoke()
                    if (callback != null) send(editorReply(reply, method), true)
                    if (!configured && EditorEventsFeature.isConfiguration(method, data)) {
                        configured = true
                        when (reply) {
                            is JsReply.Success -> onReady(Result.success(Unit))
                            is JsReply.Failure -> onReady(Result.failure(EditorConfigurationException(reply.code)))
                        }
                    }
                })
            }
            else -> logger.warn("dsbridge_method_denied", "method=${method.takeIf(NAME::matches) ?: "invalid"}")
        }
    }

    fun callHandler(
        method: String,
        payload: JsonElement,
        reply: (JsReply) -> Unit,
        send: (frame: String, onFailure: () -> Unit) -> Unit,
    ): () -> Unit {
        check(!closed)
        val id = ++serial
        val frame = buildJsonObject {
            put("method", method)
            put("callbackId", id)
            put("data", if (payload == JsonNull) "[]" else JsonArray(listOf(payload)).toString())
        }
        pending[id] = reply
        try {
            send(frame.toString()) { pending.remove(id)?.invoke(JsReply.Failure(JsErrorCode.SEND_FAILED)) }
        } catch (failure: Throwable) {
            pending.remove(id)
            throw failure
        }
        return { pending.remove(id) }
    }

    private fun completeCall(payload: JsonElement) {
        val result = payload as? JsonObject ?: return
        val id = (result["id"] as? JsonPrimitive)?.intOrNull ?: return
        if ((result["complete"] as? JsonPrimitive)?.booleanOrNull != true) return
        val callback = pending.remove(id) ?: return logger.debug("dsbridge_late_reply", "id=$id")
        val value = result["data"]
        val status = ((value as? JsonObject)?.get("status") as? JsonPrimitive)?.intOrNull
        logger.debug("dsbridge_reply", "id=$id status=$status")
        callback(if (value == null) JsReply.Failure(JsErrorCode.INVALID_JS_RESULT) else JsReply.Success(value))
    }

    private fun logScriptError(payload: JsonElement) {
        val error = payload as? JsonObject ?: return
        val type = error.text("type")?.takeIf { it in setOf("TypeError", "SyntaxError", "ReferenceError") }
        val line = (error["line"] as? JsonPrimitive)?.intOrNull
        val column = (error["column"] as? JsonPrimitive)?.intOrNull
        logger.warn("editor_script_error", "type=${type ?: "Error"} line=$line column=$column")
    }

    fun close() {
        closed = true
        progress?.clear()
        pending.clear()
        logger.info("dsbridge_unbound")
    }
}

internal const val EDITOR_FRAME_LIMIT = 256 * 1024

/** 保持旧 status 和 body 结构。仅传递稳定错误码，不将异常或请求参数写入网页。 */
internal fun editorReply(reply: JsReply, method: String): String = when (reply) {
    is JsReply.Success -> reply.value.toString()
    is JsReply.Failure -> buildJsonObject {
        put("status", 5000)
        put("code", reply.code)
        put("body", buildJsonObject {
            put("message", if (reply.code == ToolBridgeErrorCode.UNSUPPORTED) "$method 暂未接入" else "原生调用失败")
        })
    }.toString()
}

private val NAME = Regex("[A-Za-z_][A-Za-z0-9_.]{0,95}")
private val CALLBACK = Regex("dscb[0-9]{1,10}")
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.content

private fun decodeFrame(raw: String?): JsonObject? {
    if (raw == null || raw.length > EDITOR_FRAME_LIMIT) return null
    return try {
        Json.parseToJsonElement(raw) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }
}
