package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.document.PageRequest
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import com.jdcr.toolbridge.device.EditorDevices
import com.jdcr.toolbridge.feature.EditorEventsFeature
import com.jdcr.toolbridge.feature.EditorPageFeature
import com.jdcr.toolbridge.feature.KnWorkContext
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.feature.files.EditorFilesFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.session.ToolBridgeConfiguration
import kotlinx.serialization.json.JsonElement
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 一轮 KN 文档的实现、放行列表、脚本声明使用同一份注册结果。仅示例显式开启占位。 */
class KnEditorBindings(
    url: String,
    startTimeMs: Long,
    internal val devices: EditorDevices,
    onExitRequest: () -> Unit,
    platformName: String,
    safeAreaTop: () -> Double,
    onNotice: (String) -> Unit,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
    syncValues: Map<String, JsonElement> = emptyMap(),
    features: List<ToolBridgeFeature> = emptyList(),
    includePlaceholders: Boolean = false,
    enableSessionFiles: Boolean = false,
    workContext: KnWorkContext? = null,
) {
    private val files = if (enableSessionFiles) EditorFilesFeature(logger) else null
    internal val methods: EditorMethods
    val configuration: ToolBridgeConfiguration
    val request: PageRequest
    val placeholderMethods: Set<String> get() = methods.placeholders

    /** 可由页面释放及桥解绑重复调用。切后台仅停用设备，保留尚未关闭的作品文件。 */
    fun close() {
        files?.close()
        devices.close()
    }

    init {
        val builder = ToolBridgeHandlerRegistry.Builder()
        val page = EditorPageFeature(platformName, safeAreaTop, { devices.isForeground }, onNotice, workContext)
        val events = EditorEventsFeature(startTimeMs, onExitRequest, logger)
        builder.installFeatures(listOfNotNull(events, page, devices, files) + features)
        // 同步读不能等待主线程。虚拟目录与文件实现必须成对启用，不覆盖宿主提供的目录。
        val directories = files?.directorySnapshots.orEmpty()
        require(syncValues.keys.none { it in directories }) { "会话文件与宿主目录不能同时启用" }
        val values = syncValues + directories
        for ((name, value) in values) {
            require(name in ToolJsApiCatalog.syncInboundMethods && name !in EditorEventsFeature.methods)
            builder.register(name) { ToolBridgeReply.success(value) }
        }
        val implemented = builder.build().methodNames
        val missing = if (includePlaceholders) ToolJsApiCatalog.inboundMethods - implemented else emptySet()
        var lastNotice: TimeMark? = null
        for (name in missing) {
            builder.register(name) {
                logger.warn("kn_method_placeholder", "method=$name")
                // KN 启动时会连续调用多个可选接口。每次都回包，短提示合并。
                val elapsed = lastNotice?.elapsedNow()?.inWholeMilliseconds
                if (devices.isForeground && (elapsed == null || elapsed >= 1800)) {
                    lastNotice = TimeSource.Monotonic.markNow()
                    try {
                        onNotice("$name 暂未接入")
                    } catch (failure: Exception) {
                        logger.warn("kn_notice_failed", "method=$name", failure)
                    }
                }
                ToolBridgeReply.unsupported(name)
            }
        }
        val registry = builder.build()
        methods = EditorMethods(registry.methodNames, missing, values)
        request = PageRequest(url = url, bridgeEnable = true, allowedMethods = methods.names)
        configuration = ToolBridgeConfiguration(handlers = registry, routerTimeoutMs = 90_000L, logger = logger)
    }
}

/** 旧入口仅声明事件和已选择的设备。未知名称永远不进入路由。 */
internal class EditorMethods(
    val names: Set<String> = EditorEventsFeature.methods,
    val placeholders: Set<String> = emptySet(),
    val syncValues: Map<String, JsonElement> = emptyMap(),
) {
    val synchronous = names.intersect(ToolJsApiCatalog.syncInboundMethods)
    val asynchronous = names - synchronous

    init {
        require(names.all(ToolJsApiCatalog::containsInbound))
        require(names.containsAll(placeholders))
        require(synchronous.containsAll(syncValues.keys))
        require((synchronous - placeholders - syncValues.keys - EditorEventsFeature.methods).isEmpty()) {
            "同步数据方法必须提供对应的文档快照"
        }
    }
}
