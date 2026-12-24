package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.exception.JsErrorCode
import com.jdcr.hybrid.router.JsModule
import com.jdcr.hybrid.router.JsRouter
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun interface ToolBridgeMethodHandler {
    suspend fun handle(payload: JsonElement): JsReply
}

/** 按完整 JS 方法名保存平台能力，避免把 Android 类型带入 commonMain。 */
class ToolBridgeHandlerRegistry private constructor(
    private val handlers: Map<String, ToolBridgeMethodHandler>,
) {
    suspend fun dispatch(fullName: String, payload: JsonElement): JsReply =
        dispatchInternal(fullName, payload, logger = defaultToolBridgeLogger)

    internal suspend fun dispatchInternal(
        fullName: String,
        payload: JsonElement,
        onHandlerError: (Throwable) -> Unit = {},
        logger: ToolBridgeLogger = defaultToolBridgeLogger,
        timeoutMs: Long? = null,
    ): JsReply {
        logger.debug("js_api_dispatch_start", "method=$fullName payload=${payloadKind(payload)}")
        val handler = handlers[fullName] ?: run {
            logger.warn("js_api_unsupported", "method=$fullName")
            return ToolBridgeReply.unsupported(fullName)
        }
        return try {
            val result = if (timeoutMs == null) {
                handler.handle(payload)
            } else {
                withTimeoutOrNull(timeoutMs) { handler.handle(payload) } ?: run {
                    logger.error("js_api_dispatch_timeout", "method=$fullName timeoutMs=$timeoutMs")
                    return JsReply.Failure(JsErrorCode.METHOD_REPLY_TIMEOUT, "JS方法回复超时")
                }
            }
            result.also { reply ->
                when (reply) {
                    is JsReply.Success -> logger.debug("js_api_dispatch_success", "method=$fullName")
                    is JsReply.Failure -> logger.warn(
                        "js_api_dispatch_failure",
                        "method=$fullName code=${reply.code}",
                    )
                }
            }
        } catch (cancel: CancellationException) {
            logger.debug("js_api_dispatch_cancelled", "method=$fullName")
            throw cancel
        } catch (error: Exception) {
            logger.error("js_api_dispatch_exception", "method=$fullName", error)
            reportHandlerError(onHandlerError, error)
            ToolBridgeReply.failed()
        }
    }

    private fun reportHandlerError(onHandlerError: (Throwable) -> Unit, error: Throwable) {
        try {
            onHandlerError(error)
        } catch (_: Exception) {
            // 诊断回调属于旁路，不能覆盖本次稳定的失败回包。
        }
    }

    private fun payloadKind(payload: JsonElement): String = when (payload) {
        JsonNull -> "null"
        is JsonObject -> "object"
        is JsonArray -> "array"
        is JsonPrimitive -> "primitive"
    }

    internal val methodNames: Set<String> get() = handlers.keys

    internal fun handler(name: String): ToolBridgeMethodHandler = handlers.getValue(name)

    fun contains(fullName: String): Boolean = fullName in handlers

    class Builder {
        private val handlers = linkedMapOf<String, ToolBridgeMethodHandler>()

        internal fun installFeatures(features: List<ToolBridgeFeature>): Builder {
            val ids = mutableSetOf<String>()
            features.forEach { feature ->
                require(feature.id.isNotBlank()) { "ToolBridgeFeature id 不能为空" }
                check(ids.add(feature.id)) { "重复 ToolBridgeFeature: ${feature.id}" }
                feature.install(this)
            }
            return this
        }

        fun registerAll(registry: ToolBridgeHandlerRegistry): Builder {
            registry.handlers.forEach { (fullName, handler) -> register(fullName, handler) }
            return this
        }

        fun register(fullName: String, handler: ToolBridgeMethodHandler): Builder {
            require(fullName in ToolJsApiCatalog.inboundMethods) {
                "不能为未登记的网页到原生方法注册处理器: $fullName"
            }
            check(handlers.put(fullName, handler) == null) { "重复注册 JS 方法: $fullName" }
            return this
        }

        fun register(
            namespace: String,
            method: String,
            handler: ToolBridgeMethodHandler,
        ): Builder = register("$namespace.$method", handler)

        fun registerModule(
            namespace: String,
            methods: Map<String, ToolBridgeMethodHandler>,
        ): Builder {
            methods.forEach { (method, handler) -> register(namespace, method, handler) }
            return this
        }

        fun build(): ToolBridgeHandlerRegistry = ToolBridgeHandlerRegistry(handlers.toMap())
    }

    companion object {
        fun empty(): ToolBridgeHandlerRegistry = Builder().build()
    }
}

/** 为完整兼容清单创建路由。未接入的平台能力会明确返回 UNSUPPORTED。 */
fun ToolBridgeHandlerRegistry.createRouter(
    timeoutMs: Long? = 15_000,
    onHandlerError: (Throwable) -> Unit = {},
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): JsRouter {
    require(timeoutMs == null || timeoutMs > 0) { "JS 超时时间必须大于 0" }
    val modules = ToolJsApiCatalog.routerModules
        .filter { it.direction != com.jdcr.toolbridge.api.ToolJsApiDirection.NATIVE_TO_JAVA_SCRIPT }
        .map { module ->
            JsModule(
                namespace = module.namespace,
                methods = module.routerMethods.associateWith { method ->
                    {
                        payload: JsonElement ->
                        dispatchInternal(
                            fullName = "${module.namespace}.$method",
                            payload = payload,
                            onHandlerError = onHandlerError,
                            logger = logger,
                            timeoutMs = timeoutMs,
                        )
                    }
                },
            )
        }
    return JsRouter(
        *modules.toTypedArray(),
        // 仅在 handler 外计时一次，避免外层先取消任务而丢失方法级超时日志。
        timeoutMs = null,
        jsToNativeError = { error ->
            logger.error("js_api_router_exception", error = error)
            onHandlerError(error)
        },
    )
}
