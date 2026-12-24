package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.bridge.JsReply
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 进度独立于 JsCall 的唯一终态。回调仅在本轮文档和当前处理协程内有效。 */
internal suspend fun reportEditorProgress(value: JsonElement) {
    val context = currentCoroutineContext()
    context.ensureActive()
    context[ProgressSink]?.emit?.invoke(value)
}

private class ProgressSink(val emit: (JsonElement) -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ProgressSink>
}

/**
 * 从 DSBridge 到 JsRouter 会原样传递同一份 JsonElement。按本次解码出来的对象区分
 * 内容完全相同的并发请求，避免往业务 payload 塞入可被网页伪造的回调标识。
 */
internal class EditorProgress {
    private val listeners = mutableListOf<Pair<JsonElement, ProgressSink>>()

    fun listen(payload: JsonElement, emit: (JsonElement) -> Unit): () -> Unit {
        if (payload !is JsonObject || payload["needProgress"] != JsonPrimitive(true)) return {}
        val entry = payload to ProgressSink(emit)
        listeners += entry
        return { listeners.remove(entry) }
    }

    suspend fun handle(handler: ToolBridgeMethodHandler, payload: JsonElement): JsReply {
        val sink = listeners.firstOrNull { it.first === payload }?.second ?: return handler.handle(payload)
        return withContext(sink) { handler.handle(payload) }
    }

    fun clear() = listeners.clear()
}
