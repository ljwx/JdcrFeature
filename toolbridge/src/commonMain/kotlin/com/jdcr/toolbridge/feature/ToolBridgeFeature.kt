package com.jdcr.toolbridge.feature

import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry

/** 一个按业务域交付的能力包，只负责把自己的 JS handler 加入注册表。 */
interface ToolBridgeFeature {
    val id: String

    fun install(registry: ToolBridgeHandlerRegistry.Builder): Unit
}
