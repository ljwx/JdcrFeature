package com.jdcr.toolbridge.device.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.device.deviceResult
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.session.ToolBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal fun editorDialogFeature(
    bridge: () -> ToolBridge?,
    show: (EditorDialog) -> (() -> Unit)?,
): EditorDeviceFeature = EditorDialogFeature(show) { message ->
    bridge()?.callJavaScript("application.onMessage", message)
}

/** 文本框以打开为入站终态，后续校验由当前文档发起。列表直接等用户提交一次。 */
internal class EditorDialogFeature(
    private val show: (EditorDialog) -> (() -> Unit)?,
    private val notifyWeb: suspend (JsonObject) -> JsReply?,
) : EditorDeviceFeature {
    override val id = "editorDialogs"
    override val methods = setOf(INPUT, CONFIG, CONFIG_ARRAY, LIST)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: EditorDialog? = null
    private var closed = false

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        methods.forEach { method ->
            registry.register(method) { payload ->
                if (closed || active != null) return@register deviceResult(10000)
                val form = (payload as? JsonObject)?.let { parseDialog(method, it) }
                if (form == null) {
                    if (method != LIST) sendCancel()
                    return@register ToolBridgeReply.invalidPayload()
                }
                open(form)
            }
        }
    }

    private suspend fun open(form: DialogForm): JsReply {
        val dialog = EditorDialog(form, ::submit, ::cancel)
        active = dialog
        try {
            dialog.dismiss = show(dialog)
            if (dialog.dismiss == null) {
                cancel(dialog)
                return if (form is ListForm) deviceResult(body = cancelled) else deviceResult(10000)
            }
            if (form is TextForm) return deviceResult()
            return deviceResult(body = dialog.listResult.await())
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            defaultToolBridgeLogger.warn("editor_dialog_open_failed")
            cancel(dialog)
            return ToolBridgeReply.failed()
        } finally {
            if (form is ListForm) release(dialog)
        }
    }

    private fun submit(dialog: EditorDialog) {
        if (active !== dialog || dialog.submitting) return
        when (val form = dialog.form) {
            is ListForm -> {
                val result = form.result()
                release(dialog)
                dialog.listResult.complete(result)
            }
            is TextForm -> {
                if (!form.validLength()) {
                    dialog.error = "输入超过长度限制，请缩短后重试"
                    return
                }
                dialog.submitting = true
                dialog.error = null
                val payload = form.result()
                dialog.validation = scope.launch {
                    val reply = try {
                        completeText(payload)
                    } catch (cancelled: CancellationException) {
                        if (active === dialog) {
                            dialog.submitting = false
                            dialog.error = "校验已中断，请检查后重试"
                        }
                        throw cancelled
                    }
                    if (active !== dialog) return@launch
                    val body = reply?.get("body") as? JsonObject
                    if ((reply?.get("status") as? JsonPrimitive)?.intOrNull == 2000 &&
                        (body?.get("success") as? JsonPrimitive)?.booleanOrNull == true
                    ) {
                        release(dialog)
                    } else {
                        dialog.error = (body?.get("message") as? JsonPrimitive)?.contentOrNull
                            ?.takeIf { it.isNotBlank() } ?: "网页未确认，请检查后重试"
                        dialog.submitting = false
                    }
                }
            }
        }
    }

    private suspend fun completeText(payload: JsonObject): JsonObject? = try {
        val result = notifyWeb(buildJsonObject {
            put("name", "completeText")
            put("payload", payload)
        })
        (result as? JsReply.Success)?.value as? JsonObject
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        defaultToolBridgeLogger.warn("editor_dialog_delivery_failed")
        null
    }

    private fun sendCancel() {
        scope.launch { completeText(cancelled) }
    }

    private fun cancel(dialog: EditorDialog) {
        if (active !== dialog) return
        release(dialog)
        if (dialog.form is ListForm) {
            dialog.listResult.complete(cancelled)
        } else if (dialog.submitting) {
            // 已交给网页校验的输入可能产生业务副作用，不能再投递第二次终态。
            dialog.validation?.cancel()
        } else if (!closed) {
            sendCancel()
        }
    }

    private fun release(dialog: EditorDialog) {
        if (active !== dialog) return
        active = null
        val dismiss = dialog.dismiss
        dialog.dismiss = null
        try {
            dismiss?.invoke()
        } catch (_: Exception) {
            defaultToolBridgeLogger.warn("editor_dialog_dismiss_failed")
        }
    }

    override fun stop() {
        active?.let(::cancel)
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
        scope.cancel()
    }

    companion object {
        const val INPUT = "dialog.openInputDialog"
        const val CONFIG = "dialog.openInputDialogWithConfig"
        const val CONFIG_ARRAY = "dialog.openInputDialogWithConfigArray"
        const val LIST = "dialog.openListEditorDialog"
        private val cancelled = buildJsonObject { put("type", "cancel") }
    }
}

internal class EditorDialog(
    val form: DialogForm,
    private val onSubmit: (EditorDialog) -> Unit,
    private val onCancel: (EditorDialog) -> Unit,
) {
    var dismiss: (() -> Unit)? = null
    var validation: Job? = null
    val listResult = CompletableDeferred<JsonObject>()
    var submitting by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun submit() = onSubmit(this)
    fun cancel() {
        if (!submitting) onCancel(this)
    }
}
