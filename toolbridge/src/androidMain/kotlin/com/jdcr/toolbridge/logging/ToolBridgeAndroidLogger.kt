package com.jdcr.toolbridge.logging

import android.util.Log

private const val TAG = "JdcrToolBridge"

actual val defaultToolBridgeLogger: ToolBridgeLogger = ToolBridgeLogger { level, event, message, error ->
    val text = buildString {
        append(event)
        if (!message.isNullOrBlank()) {
            append(" ")
            append(message)
        }
        if (error != null) append(" error=${error.javaClass.simpleName}")
    }
    when (level) {
        ToolBridgeLogLevel.DEBUG -> Log.d(TAG, text)
        ToolBridgeLogLevel.INFO -> Log.i(TAG, text)
        ToolBridgeLogLevel.WARN -> Log.w(TAG, text)
        ToolBridgeLogLevel.ERROR -> Log.e(TAG, text)
    }
}
