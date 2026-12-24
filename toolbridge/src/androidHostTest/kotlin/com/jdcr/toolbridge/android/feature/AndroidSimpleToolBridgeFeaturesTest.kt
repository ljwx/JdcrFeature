package com.jdcr.toolbridge.android.feature

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AndroidSimpleToolBridgeFeaturesTest {
    @Test
    fun legacyResultShapeIsStable() {
        val result = toolResult(body = JsonNull).jsonObject

        assertEquals(STATUS_SUCCESS, result.getValue("status").jsonPrimitive.int)
        assertTrue(result.containsKey("body"))
    }

    @Test
    fun storageAndBundleDirectoriesKeepLegacyScheme() {
        val storage = toolResult(body = kotlinx.serialization.json.buildJsonObject {
            put("dir", "$SCHEME_URL/cache")
        }).jsonObject
        val bundle = toolResult(body = kotlinx.serialization.json.buildJsonObject {
            put("dir", SCHEME_URL)
        }).jsonObject

        assertEquals("$SCHEME_URL/cache", storage.getValue("body").jsonObject.getValue("dir").jsonPrimitive.content)
        assertEquals(SCHEME_URL, bundle.getValue("body").jsonObject.getValue("dir").jsonPrimitive.content)
    }

    @Test
    fun localFileAcceptsLegacyAndFileSchemes() {
        val temp = createTempFile(prefix = "toolbridge-").toFile()
        try {
            assertEquals(temp, toLocalFile(temp.absolutePath))
            assertEquals(temp, toLocalFile("$SCHEME_URL${temp.absolutePath}"))
            assertEquals(null, toLocalFile("  "))
            assertNotNull(toLocalFile(temp.absolutePath))
        } finally {
            temp.delete()
        }
    }
}
