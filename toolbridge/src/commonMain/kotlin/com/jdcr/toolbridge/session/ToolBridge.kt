package com.jdcr.toolbridge.session

import com.jdcr.hybrid.JdcrHybrid
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.document.Document
import com.jdcr.hybrid.document.PageRequest
import com.jdcr.hybrid.host.HostLease
import com.jdcr.hybrid.host.HybridHost
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.safeToolBridgeUrlLabel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** 一轮网页会话的唯一业务持有者。宿主挂载仍由 jdcrhybrid 的 HostLease 管理。 */
class ToolBridge internal constructor(
    private val hybrid: JdcrHybrid,
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
) {
    /** 仅供 CMP 入口复用同一会话，业务调用方不直接依赖底层引擎。 */
    internal val engine: JdcrHybrid get() = hybrid

    val document: Document? get() = hybrid.document

    val isAttached: Boolean get() = hybrid.isAttached

    val isDestroyed: Boolean get() = hybrid.isDestroyed

    fun attach(host: HybridHost): Result<HostLease> {
        logger.debug("host_attach_start")
        return hybrid.attach(host).also { logResult("host_attach_end", it) }
    }

    fun transfer(host: HybridHost): Result<HostLease> {
        logger.debug("host_transfer_start")
        return hybrid.transfer(host).also { logResult("host_transfer_end", it) }
    }

    fun load(request: PageRequest): Document {
        logger.info(
            "document_load_start",
            "url=${safeToolBridgeUrlLabel(request.url)} bridge=${request.bridgeEnable} timeoutMs=${request.startupTimeoutMs}",
        )
        return hybrid.load(request)
    }

    suspend fun callJavaScript(
        method: String,
        payload: JsonElement = JsonNull,
    ): JsReply {
        validateOutbound(method)
        logger.debug("js_api_call_start", "direction=native_to_js method=$method")
        return try {
            hybrid.callJs(method, payload).also { logReply("js_api_call_end", method, it) }
        } catch (cancel: CancellationException) {
            logger.debug("js_api_call_cancelled", "method=$method")
            throw cancel
        } catch (error: Exception) {
            logger.error("js_api_call_exception", "method=$method", error)
            throw error
        }
    }

    suspend fun callJavaScript(
        namespace: String,
        method: String,
        payload: JsonElement = JsonNull,
    ): JsReply = callJavaScript("$namespace.$method", payload)

    suspend fun callJavaScriptLatest(
        key: String,
        method: String,
        payload: JsonElement = JsonNull,
    ): JsReply {
        validateOutbound(method)
        logger.debug("js_api_call_latest_start", "keyPresent=${key.isNotBlank()} method=$method")
        return try {
            hybrid.callJsLatest(key, method, payload).also { logReply("js_api_call_latest_end", method, it) }
        } catch (cancel: CancellationException) {
            logger.debug("js_api_call_latest_cancelled", "method=$method")
            throw cancel
        } catch (error: Exception) {
            logger.error("js_api_call_latest_exception", "method=$method", error)
            throw error
        }
    }

    suspend fun callJavaScriptLatest(
        key: String,
        namespace: String,
        method: String,
        payload: JsonElement = JsonNull,
    ): JsReply = callJavaScriptLatest(key, "$namespace.$method", payload)

    fun emitEvent(name: String, payload: JsonElement = JsonNull): Boolean =
        hybrid.emitEvent(name, payload).also { accepted ->
            logger.debug("js_event_emit", "name=$name accepted=$accepted")
        }

    fun destroy(): Unit {
        logger.info("hybrid_destroy_start")
        hybrid.destroy()
        logger.info("hybrid_destroy_end")
    }

    internal fun logReady(request: PageRequest) {
        logger.info("document_ready", "url=${safeToolBridgeUrlLabel(request.url)} bridge=${request.bridgeEnable}")
    }

    internal fun logDocumentError(request: PageRequest, error: Throwable) {
        logger.error(
            "document_error",
            "url=${safeToolBridgeUrlLabel(request.url)} bridge=${request.bridgeEnable}",
            error,
        )
    }

    private fun validateOutbound(method: String) {
        if (!ToolJsApiCatalog.containsOutbound(method)) {
            logger.warn("js_api_call_rejected", "direction=native_to_js method=$method reason=unregistered")
            throw IllegalArgumentException("未登记的原生到网页 JS 方法: $method")
        }
    }

    private fun logReply(event: String, method: String, reply: JsReply) {
        when (reply) {
            is JsReply.Success -> logger.debug(event, "method=$method result=success")
            is JsReply.Failure -> logger.warn(event, "method=$method result=failure code=${reply.code}")
        }
    }

    private fun logResult(event: String, result: Result<*>) {
        result.exceptionOrNull()?.let { logger.error(event, error = it) }
            ?: logger.debug(event, "result=success")
    }
}
