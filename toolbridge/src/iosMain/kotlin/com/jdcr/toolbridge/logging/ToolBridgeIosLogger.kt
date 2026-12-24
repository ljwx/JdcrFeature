package com.jdcr.toolbridge.logging

actual val defaultToolBridgeLogger: ToolBridgeLogger = ToolBridgeLogger { level, event, message, error ->
    val text = buildString {
        append("JdcrToolBridge ")
        append(level.name)
        append(" ")
        append(event)
        if (!message.isNullOrBlank()) {
            append(" ")
            append(message)
        }
        if (error != null) {
            append(" error=")
            append(error::class.simpleName)
        }
    }
    println(text)
}
