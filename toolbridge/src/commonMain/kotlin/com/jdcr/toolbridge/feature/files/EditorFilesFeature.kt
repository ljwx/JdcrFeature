package com.jdcr.toolbridge.feature.files

import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 每个编辑器会话持有一个实例。仅提供文本读写，不向网页暴露宿主文件系统。 */
internal class EditorFilesFeature(
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
) : ToolBridgeFeature {
    override val id: String = "editorFiles"
    private val files = SessionFiles()
    val directorySnapshots = mapOf(
        "files.getStorageDir" to result(OK, buildJsonObject { put("dir", STORAGE_DIR) }),
        "files.getBundleDir" to result(OK, buildJsonObject { put("dir", BUNDLE_DIR) }),
    )

    override fun install(registry: ToolBridgeHandlerRegistry.Builder) {
        methods.forEach { method ->
            registry.register(method) { payload ->
                val reply = handle(method, payload as? JsonObject)
                val status = reply.getValue("status")
                val details = "method=$method status=$status"
                if (status == JsonPrimitive(OK) || (method == EXISTS && status == JsonPrimitive(MISSING))) {
                    logger.debug("editor_file_result", details)
                } else {
                    logger.warn("editor_file_failed", details)
                }
                ToolBridgeReply.success(reply)
            }
        }
    }

    fun close() {
        files.close()
    }

    private fun handle(method: String, args: JsonObject?): JsonObject {
        if (files.closed) return result(CLOSED)
        if (method == READ_TOOL || method == WRITE_TOOL) return toolFile(method, args)
        if (method == DELETE) return delete(args?.get("urls") as? JsonArray)

        val path = SessionFiles.storagePath(args?.get("url").text(), method == LIST || method == EXISTS)
            ?: return result(INVALID_URL)
        return when (method) {
            WRITE -> {
                val data = args?.get("data").text() ?: return result(INVALID_ARGUMENT)
                result(if (files.write(path, data)) OK else WRITE_FAILED)
            }
            READ -> {
                val text = files.read(path)
                when {
                    text != null -> result(OK, buildJsonObject { put("dataUrl", text) })
                    files.exists(path) -> result(READ_FAILED, emptyBody)
                    else -> result(MISSING, emptyBody)
                }
            }
            EXISTS -> result(if (files.exists(path)) OK else MISSING)
            LIST -> {
                val names = files.list(path)
                val body = buildJsonObject { if (names != null) put("fileNames", JsonArray(names.map(::JsonPrimitive))) }
                // 旧 ReadFilesOrDirectoryResult 在两层 IResult 中，网页按 body.body.fileNames 读取。
                val status = if (names != null) OK else if (files.exists(path)) READ_FAILED else MISSING
                result(status, result(OK, body))
            }
            else -> result(INVALID_ARGUMENT)
        }
    }

    private fun delete(urls: JsonArray?): JsonObject {
        if (urls == null || urls.size > SessionFiles.MAX_FILES) return result(INVALID_ARGUMENT)
        val paths = mutableSetOf<String>()
        for (url in urls) {
            val path = SessionFiles.storagePath(url.text(), allowDirectory = true)
            if (path == null || path == STORAGE_DIR) return result(INVALID_URL)
            paths += path
        }
        return result(if (files.delete(paths)) OK else WRITE_FAILED)
    }

    private fun toolFile(method: String, args: JsonObject?): JsonObject {
        val path = SessionFiles.toolPath(args?.get("fileName").text()) ?: return invalidToolRequest
        if (method == WRITE_TOOL) {
            val text = args?.get("content").text() ?: return invalidToolRequest
            return if (files.write(path, text)) result(OK) else toolFailure
        }
        val text = files.read(path) ?: return toolFailure
        return result(OK, buildJsonObject { put("content", text) })
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        const val STORAGE_DIR = SessionFiles.STORAGE_DIR
        const val BUNDLE_DIR = "codemaotools://"

        private const val READ = "files.read"
        private const val WRITE = "files.write"
        private const val EXISTS = "files.fileExists"
        private const val LIST = "files.readFilesOfDirectory"
        private const val DELETE = "files.deleteFilesAtPath"
        private const val READ_TOOL = "files.readFromCurrentToolPath"
        private const val WRITE_TOOL = "files.writeToCurrentToolPath"
        val methods = setOf(READ, WRITE, EXISTS, LIST, DELETE, READ_TOOL, WRITE_TOOL)

        private const val OK = 2000
        private const val CLOSED = 5000
        private const val INVALID_ARGUMENT = 7125
        private const val INVALID_URL = 7140
        private const val WRITE_FAILED = 7141
        private const val READ_FAILED = 7142
        private const val MISSING = 7143
        private val emptyBody = buildJsonObject {}
        private val invalidToolRequest = result(31617, buildJsonObject { put("message", "前端数据异常") })
        private val toolFailure = result(31619, emptyBody)

        private fun result(status: Int, body: JsonObject? = null) = buildJsonObject {
            put("status", status)
            if (body != null) put("body", body)
        }
    }
}
