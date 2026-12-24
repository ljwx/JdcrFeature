package com.jdcr.toolbridge.ios

import com.jdcr.hybrid.JdcrHybrid
import com.jdcr.hybrid.core.HybridBackend
import com.jdcr.hybrid.core.HybridFactory
import com.jdcr.hybrid.ios.IosHybridFactory
import com.jdcr.hybrid.ios.localBundleBackend
import com.jdcr.toolbridge.factory.ToolBridgeFactory
import com.jdcr.toolbridge.session.ToolBridge
import com.jdcr.toolbridge.session.ToolBridgeConfiguration
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.info

class ToolBridgeIosFactory(
    private val configuration: ToolBridgeConfiguration = ToolBridgeConfiguration(),
    private val createBackend: () -> HybridBackend = { localBundleBackend() },
) : HybridFactory, ToolBridgeFactory {
    private val delegate = IosHybridFactory(
        createBackend = createBackend,
        createRouter = configuration::createRouter,
    )

    override fun create(): Result<JdcrHybrid> {
        configuration.logger.info("hybrid_factory_create_start")
        return delegate.create().also { result ->
            result.exceptionOrNull()?.let { configuration.logger.error("hybrid_factory_create_failed", error = it) }
                ?: configuration.logger.info("hybrid_factory_create_success")
        }
    }

    override fun createBridge(): Result<ToolBridge> = create().map { ToolBridge(it, configuration.logger) }
}
