package com.jdcr.toolbridge.logging

/** ToolBridge 的可替换日志级别。日志正文不应包含业务 payload。 */
enum class ToolBridgeLogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

fun interface ToolBridgeLogger {
    fun log(
        level: ToolBridgeLogLevel,
        event: String,
        message: String?,
        error: Throwable?,
    )
}

/** 各平台默认实现，Android 写入 Logcat，iOS 写入系统标准输出。 */
expect val defaultToolBridgeLogger: ToolBridgeLogger

internal fun ToolBridgeLogger.debug(event: String, message: String? = null) {
    safeLog(ToolBridgeLogLevel.DEBUG, event, message, null)
}

internal fun ToolBridgeLogger.info(event: String, message: String? = null) {
    safeLog(ToolBridgeLogLevel.INFO, event, message, null)
}

internal fun ToolBridgeLogger.warn(
    event: String,
    message: String? = null,
    error: Throwable? = null,
) {
    safeLog(ToolBridgeLogLevel.WARN, event, message, error)
}

internal fun ToolBridgeLogger.error(
    event: String,
    message: String? = null,
    error: Throwable? = null,
) {
    safeLog(ToolBridgeLogLevel.ERROR, event, message, error)
}

/** 仅保留 scheme、host 和 path，避免把签名、token 等 query 写入日志。 */
internal fun safeToolBridgeUrlLabel(url: String): String {
    val base = url.substringBefore('?').substringBefore('#')
    val schemeEnd = base.indexOf("://")
    if (schemeEnd < 0) return base
    val authorityStart = schemeEnd + 3
    val pathStart = base.indexOf('/', authorityStart)
    val authority = if (pathStart < 0) base.substring(authorityStart) else base.substring(authorityStart, pathStart)
    val path = if (pathStart < 0) "/" else base.substring(pathStart).ifBlank { "/" }
    return "${base.substring(0, schemeEnd)}://${authority.substringAfterLast('@')}$path"
}

private fun ToolBridgeLogger.safeLog(
    level: ToolBridgeLogLevel,
    event: String,
    message: String?,
    error: Throwable?,
) {
    try {
        log(level, event, message, error)
    } catch (_: Exception) {
        // 日志是诊断旁路，不能改变 JSAPI 的业务回包。
    }
}
