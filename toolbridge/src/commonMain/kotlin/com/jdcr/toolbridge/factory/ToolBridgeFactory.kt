package com.jdcr.toolbridge.factory

import com.jdcr.toolbridge.session.ToolBridge

/** 面向业务的创建入口，隐藏底层 JdcrHybrid 的创建细节。 */
fun interface ToolBridgeFactory {
    fun createBridge(): Result<ToolBridge>
}
