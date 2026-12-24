package com.jdcr.toolbridge.feature.files

import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.EDITOR_FRAME_LIMIT
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.feature.files.EditorFilesFeature.Companion.STORAGE_DIR
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EditorFilesFeatureTest {
    private val logs = mutableListOf<String>()
    private val files = EditorFilesFeature(ToolBridgeLogger { _, event, message, _ -> logs += "$event $message" })
    private val registry = ToolBridgeHandlerRegistry.Builder().also(files::install).build()
    private val url = "$STORAGE_DIR/probe/测试.txt"

    @Test
    fun synchronousDirectoriesUseTheSameRootAsAsyncHandlers() {
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"dir":"codemaotools://kn-session"}}"""),
            files.directorySnapshots.getValue("files.getStorageDir"),
        )
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"dir":"codemaotools://"}}"""),
            files.directorySnapshots.getValue("files.getBundleDir"),
        )
        assertEquals(STORAGE_DIR, SessionFiles.storagePath(STORAGE_DIR, allowDirectory = true))
        assertTrue(files.directorySnapshots.keys.intersect(registry.methodNames).isEmpty())
    }

    @Test
    fun webStorageRoundTripAndDirectoryEnvelope() = runTest {
        assertEquals(EditorFilesFeature.methods, registry.methodNames)
        assertEquals(7, registry.methodNames.size)
        val data = "{\"key\":\"私密内容\"}\n"
        assertEquals(status(2000), write(url, data))
        assertEquals(status(2000), call("fileExists", url))
        assertEquals(status(2000), call("fileExists", "$STORAGE_DIR/probe"))
        assertEquals(data, read(url))
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"status":2000,"body":{"fileNames":["测试.txt"]}}}"""),
            call("readFilesOfDirectory", "$STORAGE_DIR/probe/"),
        )
        assertEquals(status(2000), write(url, ""))
        assertEquals("", read(url))
        assertEquals(status(2000), delete(url))
        assertEquals(status(7143), call("fileExists", url))
        assertEquals(Json.parseToJsonElement("""{"status":7143,"body":{}}"""), call("read", url))
        assertTrue(logs.any { "editor_file_result" in it && "files.fileExists" in it && "7143" in it })
        assertTrue(logs.any { "editor_file_failed" in it && "method=files.read " in it && "7143" in it })
        assertFalse(logs.any { "测试.txt" in it || "私密内容" in it })
    }

    @Test
    fun validatesWholeBatchBeforeRemovingAnything() = runTest {
        val sibling = "$STORAGE_DIR/probe2/file"
        write(url, "a")
        write(sibling, "b")
        for (bad in listOf(
            STORAGE_DIR, "$STORAGE_DIR/", "/tmp/local", "file:///tmp/local", "codemaotools://other/session",
            "$STORAGE_DIR/../x", "$STORAGE_DIR/a/./x", "$STORAGE_DIR//file", "$STORAGE_DIR/%2e%2e/local",
            "$STORAGE_DIR/a\\b", "$STORAGE_DIR/a\u0000b", "$STORAGE_DIR/a?b", "$STORAGE_DIR/a#x",
            "$STORAGE_DIR/" + "a".repeat(241),
        )) {
            assertEquals(status(7140), write(bad, "x"))
            assertEquals(status(7140), delete(url, bad))
        }
        assertEquals("a", read(url))
        assertEquals(status(2000), delete("$STORAGE_DIR/probe/"))
        assertEquals(status(2000), delete(url))
        assertEquals(status(7143), call("fileExists", url))
        assertEquals("b", read(sibling))
    }

    @Test
    fun malformedDataAndFileDirectoryConflictsAreRejected() = runTest {
        write(url, "keep")
        val invalidWrite = buildJsonObject {
            put("url", url)
            put("data", 1)
        }
        assertEquals(status(7125), invoke("write", invalidWrite))
        assertEquals(status(7125), call("deleteFilesAtPath", url))
        assertEquals(JsonPrimitive(7142), call("readFilesOfDirectory", url)["status"])
        assertEquals(JsonPrimitive(7142), call("read", "$STORAGE_DIR/probe")["status"])
        assertEquals("keep", read(url))
    }

    @Test
    fun toolFilesAreSeparateAndCloseIsFinal() = runTest {
        val tool = buildJsonObject { put("fileName", "probe/测试.txt") }
        assertEquals(status(2000), write(url, "ordinary"))
        assertEquals(
            status(2000),
            invoke("writeToCurrentToolPath", JsonObject(tool + ("content" to JsonPrimitive("tool")))),
        )
        assertEquals("ordinary", read(url))
        assertEquals(
            Json.parseToJsonElement("""{"status":2000,"body":{"content":"tool"}}"""),
            invoke("readFromCurrentToolPath", tool),
        )
        val bad = buildJsonObject { put("fileName", "../escape") }
        assertEquals(JsonPrimitive(31617), invoke("readFromCurrentToolPath", bad)["status"])
        assertEquals(JsonPrimitive(31619), invoke("readFromCurrentToolPath", buildJsonObject {
            put("fileName", "absent")
        })["status"])
        val another = EditorFilesFeature()
        val otherRegistry = ToolBridgeHandlerRegistry.Builder().also(another::install).build()
        assertEquals(
            JsReply.Success(status(7143)),
            otherRegistry.dispatch("files.fileExists", buildJsonObject { put("url", url) }),
        )
        files.close()
        files.close()
        assertEquals(status(5000), call("read", url))
        assertEquals(status(5000), write(url, "do not reopen"))
        assertEquals(status(5000), invoke("readFromCurrentToolPath", tool))
        another.close()
    }

    @Test
    fun limitsUtf8BytesAndKeepsWorstCaseEscapedReplyInsideFrame() = runTest {
        val text = "\u0001".repeat(SessionFiles.MAX_FILE_BYTES)
        assertEquals(status(2000), write(url, text))
        assertEquals(status(7141), write(url, "中".repeat(SessionFiles.MAX_FILE_BYTES / 3 + 1)))
        val result = call("read", url)
        val envelope = buildJsonObject {
            put("callback", "dscb1234567890")
            put("result", result.toString())
            put("complete", true)
        }
        val scriptArgument = JsonPrimitive(envelope.toString()).toString()
        assertTrue(scriptArgument.encodeToByteArray().size < EDITOR_FRAME_LIMIT)
        assertEquals(text, read(url))
    }

    @Test
    fun failedOverwriteKeepsExistingDataAndDeleteReleasesQuota() = runTest {
        val full = "f".repeat(SessionFiles.MAX_FILE_BYTES)
        val count = SessionFiles.MAX_TOTAL_BYTES / SessionFiles.MAX_FILE_BYTES
        repeat(count) { assertEquals(status(2000), write("$STORAGE_DIR/file$it", full)) }
        assertEquals(status(2000), write(url, "old"))
        assertEquals(status(7141), write(url, full))
        assertEquals("old", read(url))
        delete("$STORAGE_DIR/file0")
        assertEquals(status(2000), write(url, full))
        assertEquals(status(2000), write(url, full))
    }

    @Test
    fun emptyFilesAreCountedAndDirectoriesCannotBeOverwritten() = runTest {
        val store = SessionFiles()
        repeat(SessionFiles.MAX_FILES) { assertTrue(store.write("folder/$it", "")) }
        assertFalse(store.write("extra", ""))
        assertTrue(store.delete(setOf("folder/1")))
        assertFalse(store.write("folder", ""))
        assertFalse(store.write("folder/2/child", ""))
        assertTrue(store.write("extra", ""))
        store.close()
        assertFalse(store.write("after", ""))
    }

    private fun status(code: Int) = buildJsonObject { put("status", code) }

    private suspend fun write(url: String, data: String) = invoke("write", buildJsonObject {
        put("url", url)
        put("data", data)
    })

    private suspend fun delete(vararg urls: String) = invoke("deleteFilesAtPath", buildJsonObject {
        put("urls", JsonArray(urls.map(::JsonPrimitive)))
    })

    private suspend fun read(url: String): String {
        val result = call("read", url)
        val body = assertIs<JsonObject>(result["body"])
        return assertIs<JsonPrimitive>(body["dataUrl"]).content
    }

    private suspend fun call(method: String, url: String) =
        invoke(method, buildJsonObject { put("url", url) })

    private suspend fun invoke(method: String, data: JsonObject): JsonObject {
        val reply = registry.dispatch("files.$method", data)
        return assertIs<JsonObject>(assertIs<JsReply.Success>(reply).value)
    }
}
