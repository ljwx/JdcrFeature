package com.jdcr.toolbridge.session

import com.jdcr.hybrid.router.JsRouter
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.createRouter
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger

/** 每台 Hybrid 实例使用一份配置。配置对象本身不持有 WebView 或平台 Context。 */
class ToolBridgeConfiguration(
    val handlers: ToolBridgeHandlerRegistry = ToolBridgeHandlerRegistry.empty(),
    val routerTimeoutMs: Long? = 15_000,
    val onHandlerError: (Throwable) -> Unit = {},
    val features: List<ToolBridgeFeature> = emptyList(),
    val logger: ToolBridgeLogger = defaultToolBridgeLogger,
) {
    init {
        require(routerTimeoutMs == null || routerTimeoutMs > 0) { "JS 路由超时必须大于 0" }
    }

    private val resolvedHandlers = ToolBridgeHandlerRegistry.Builder()
        .registerAll(handlers)
        .installFeatures(features)
        .build()

    fun createRouter(): JsRouter = resolvedHandlers.createRouter(
        timeoutMs = routerTimeoutMs,
        onHandlerError = onHandlerError,
        logger = logger,
    )
}
