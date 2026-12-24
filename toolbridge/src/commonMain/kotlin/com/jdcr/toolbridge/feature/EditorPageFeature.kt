package com.jdcr.toolbridge.feature

import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.deviceResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 当前宿主的教学模式和可公开的课程信息。没有课程数据时不注册课程查询。 */
data class KnWorkContext(val newWorkMode: Boolean, val courseInfo: JsonObject? = null)

/** 页面环境按调用时的前台状态与窗口尺寸取值。 */
internal class EditorPageFeature(
    private val platformName: String,
    private val safeAreaTop: () -> Double,
    private val foreground: () -> Boolean,
    private val onNotice: (String) -> Unit,
    private val workContext: KnWorkContext?,
) : ToolBridgeFeature {
    override val id = "editorPage"

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        registry.register("common.getToolsPageVisible") {
            deviceResult(body = buildJsonObject { put("visible", foreground()) })
        }
        workContext?.let { work ->
            registry.register("common.getNewWorkMode") {
                deviceResult(body = buildJsonObject { put("newWorkMode", work.newWorkMode) })
            }
            work.courseInfo?.let { course ->
                registry.register("common.getCourseInfo") { deviceResult(body = course) }
            }
        }
        // events 的回调读取裸数值，device 的回调读取 status 和 body。
        registry.register("events.getSafeAreaTopBarHeight") {
            ToolBridgeReply.success(JsonPrimitive(safeAreaTop()))
        }
        registry.register("device.getSafeAreaTopBarHeight") {
            deviceResult(body = JsonPrimitive(safeAreaTop()))
        }
        registry.register("device.getDeviceInfo") {
            deviceResult(body = buildJsonObject {
                put("os", platformName)
                put("preloadMode", false)
            })
        }
        registry.register("dialog.showToast") { payload ->
            val text = ((payload as? JsonObject)?.get("text") as? JsonPrimitive)
                ?.takeIf { it.isString }?.content
            if (!text.isNullOrBlank() && foreground()) onNotice(text.take(160))
            deviceResult()
        }
    }
}
