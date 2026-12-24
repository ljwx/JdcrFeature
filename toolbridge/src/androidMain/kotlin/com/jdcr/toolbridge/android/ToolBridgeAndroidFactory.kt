package com.jdcr.toolbridge.android

import android.content.Context
import com.jdcr.hybrid.JdcrHybrid
import com.jdcr.hybrid.android.AndroidHybridFactory
import com.jdcr.hybrid.android.localAssetBackend
import com.jdcr.hybrid.core.HybridBackend
import com.jdcr.hybrid.core.HybridFactory
import com.jdcr.toolbridge.factory.ToolBridgeFactory
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.session.ToolBridgeConfiguration
import com.jdcr.toolbridge.session.ToolBridge

/** 默认使用 jdcrhybrid 的受控本地 assets 后端。远程页面请显式提供 backend。 */
class ToolBridgeAndroidFactory(
    context: Context,
    private val configuration: ToolBridgeConfiguration = ToolBridgeConfiguration(),
    private val createBackend: (Context) -> HybridBackend = { localAssetBackend(it) },
) : HybridFactory, ToolBridgeFactory {
    private val delegate = AndroidHybridFactory(
        context = context.applicationContext,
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
