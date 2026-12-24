package com.jdcr.toolbridge.device.audio

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.jdcraudiorecord.PcmRecording
import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.reportEditorProgress
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.device.deviceResult
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 每个文档独享一个录放通道。只接受本轮录音句柄，网页不能指定本地路径或其他网络资源。 */
internal class EditorAudioFeature(
    private val requestMicrophone: suspend () -> Boolean,
    private val source: PcmSource,
    private val playClip: suspend (clip: EditorClip, onPlaying: suspend () -> Unit) -> Boolean,
) : EditorDeviceFeature {
    override val id = "editorAudio"
    override val methods = setOf(
        CAN_RECORD, GET_PERMISSION, GET_PERMISSION_QUIET, START_RECORD, START_RECORD_AUTO,
        STOP_RECORD, PLAY, STOP, STOP_ALL,
    )

    private var closed = false
    private var task: Deferred<JsReply>? = null
    private var playerId: String? = null
    private var recorder: PcmRecording? = null
    private var clip: EditorClip? = null

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        registry.register(CAN_RECORD) {
            val available = !closed && task == null
            deviceResult(body = buildJsonObject {
                put("enable", available)
                put("reason", if (available) "voice_call_end" else "")
            })
        }
        for (method in listOf(GET_PERMISSION, GET_PERMISSION_QUIET)) {
            registry.register(method) {
                if (!closed && requestMicrophone()) deviceResult() else deviceResult(DENIED)
            }
        }
        registry.register(START_RECORD) { record(it) }
        registry.register(START_RECORD_AUTO) { payload ->
            // KN 无参或传 {mode:2}。旧版 mode 选择录音界面，本轮均走同一条会话内录音链路。
            val mode = (payload as? JsonObject)?.get("mode")
            if (mode != null && mode != JsonNull && (mode as? JsonPrimitive)?.intOrNull == null) {
                return@register deviceResult(INVALID)
            }
            record(if (payload == JsonPrimitive("")) JsonNull else payload)
        }
        registry.register(STOP_RECORD) {
            if (playerId == null) recorder?.stop() ?: task?.cancel()
            deviceResult()
        }
        registry.register(PLAY) { play(it) }
        registry.register(STOP) {
            val id = it.string("id") ?: return@register deviceResult(INVALID)
            if (playerId == id) stop()
            deviceResult()
        }
        registry.register(STOP_ALL) {
            if (playerId != null) stop()
            deviceResult()
        }
    }

    private suspend fun record(payload: JsonElement): JsReply {
        if (payload !is JsonObject && payload != JsonNull) return deviceResult(INVALID)
        val requested = (payload as? JsonObject)?.get("duration")
        val duration = when (requested) {
            null, JsonNull -> MAX_DURATION_MS
            else -> (requested as? JsonPrimitive)?.longOrNull ?: return deviceResult(INVALID)
        }
        if (duration <= 0) return deviceResult(INVALID)
        return runAudio(null) {
            if (!requestMicrophone()) return@runAudio deviceResult(DENIED)
            currentCoroutineContext().ensureActive()
            val sink = EditorClipSink(duration.coerceAtMost(MAX_DURATION_MS))
            val recording = PcmRecording(source, listOf(sink))
            recorder = recording
            val result = sink.capture(recording) ?: return@runAudio deviceResult(RECORD_FAILED)
            currentCoroutineContext().ensureActive()
            clip = result
            deviceResult(body = buildJsonObject {
                put("url", result.url)
                put("duration", result.durationMs)
                put("type", "record")
            })
        }
    }

    private suspend fun play(payload: JsonElement): JsReply {
        val id = payload.string("id") ?: return deviceResult(INVALID)
        val current = clip
        if (current == null || payload.string("url") != current.url) return playResult(id, false)
        val needProgress = (payload as? JsonObject)?.get("needProgress") == JsonPrimitive(true)
        return runAudio(id) {
            val playback = task
            var started = false
            val success = playClip(current) {
                currentCoroutineContext().ensureActive()
                if (needProgress && !started && !closed && playback === task && playback?.isActive == true) {
                    started = true
                    reportEditorProgress(buildJsonObject {
                        put("status", 2000)
                        put("body", playBody(id, 0))
                    })
                }
            }
            currentCoroutineContext().ensureActive()
            playResult(id, success)
        }
    }

    // 在首次挂起前占用通道，避免两次点击同时通过权限检查。外层路由取消必须原样传播。
    private suspend fun runAudio(id: String?, run: suspend () -> JsReply): JsReply = supervisorScope {
        if (closed || task != null) return@supervisorScope deviceResult(BUSY)
        val active = async(start = CoroutineStart.LAZY) { run() }
        task = active
        playerId = id
        try {
            active.await()
        } catch (cancel: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (id == null) deviceResult(RECORD_FAILED) else playResult(id, false)
        } catch (failure: Exception) {
            defaultToolBridgeLogger.warn("editor_audio_failed", "playback=${id != null}", failure)
            if (id == null) deviceResult(RECORD_FAILED) else playResult(id, false)
        } finally {
            task = null
            playerId = null
            recorder = null
        }
    }

    override fun stop() {
        task?.cancel()
    }

    override fun close() {
        closed = true
        stop()
        clip = null
    }

    private fun playResult(id: String, success: Boolean) = deviceResult(body = playBody(id, if (success) 1 else 2))

    private fun playBody(id: String, status: Int) = buildJsonObject {
        put("id", id)
        put("status", status)
        put("progress", if (status == 1) 1 else 0)
    }

    private fun JsonElement.string(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content

    private companion object {
        const val MAX_DURATION_MS = 5_000L
        const val BUSY = 7100
        const val DENIED = 7102
        const val INVALID = 7106
        const val RECORD_FAILED = 7107
        const val CAN_RECORD = "recorder.canRecord"
        const val GET_PERMISSION = "recorder.getPermission"
        const val GET_PERMISSION_QUIET = "recorder.getPermissionWithoutRejectDialog"
        const val START_RECORD = "recorder.startRecord"
        const val START_RECORD_AUTO = "recorder.startRecordAutoCheckPermission"
        const val STOP_RECORD = "recorder.stopRecord"
        const val PLAY = "audio.play"
        const val STOP = "audio.stop"
        const val STOP_ALL = "audio.stopAll"
    }
}
