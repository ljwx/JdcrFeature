package com.jdcr.jdcrfeature

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnDemoOptionsTest {
    @Test
    fun newWorkKeepsZeroAndOmitsPortraitStageOverride() {
        val options = KnDemoOptions(KnSource.WORK_ID, "0", landscape = false)
        assertNull(options.validationError())
        assertEquals(
            "https://tanyue-kn.codemao.cn/editor/?workId=0&toolType=TANYUE_KN" +
                "&appId=1&signature=123456&playerType=1&toolMode=normal" +
                "&start_time=123&api_env=production&traceId=load-1",
            options.editorUrl(123, "load-1"),
        )
    }

    @Test
    fun landscapeSampleAndTraceAreIndependentParameters() {
        val options = KnDemoOptions(KnSource.WORK_ID, "33373633", landscape = true)
        val query = queryOf(options.editorUrl(456, "load+1 &stageType=1"))
        assertEquals("33373633", query["workId"])
        assertEquals("2", query["stageType"])
        assertEquals("load+1 &stageType=1", query["traceId"])
    }

    @Test
    fun fileUrlRoundTripsWithoutLeakingNestedParameters() {
        val file = "https://files.example.org/积木.bcm?v=a%2Fb+1&workId=2#part"
        val options = KnDemoOptions(KnSource.FILE_URL, file, landscape = false)
        val query = queryOf(options.editorUrl(123, "load"))
        assertEquals(file, query["fileUrl"])
        assertFalse("workId" in query)
        assertFalse("courseUrl" in query)
    }

    @Test
    fun autoSaveFlagBelongsToCourseQueryBeforeItsFragment() {
        val base = "https://files.example.org/lesson"
        for ((input, expected) in listOf(
            base to "$base?noUploadSave=1",
            "$base?x=a%26b#page" to "$base?x=a%26b&noUploadSave=1#page",
            "$base#page?x=1" to "$base?noUploadSave=1#page?x=1",
        )) {
            val options = KnDemoOptions(KnSource.COURSE_URL, input, landscape = false)
            val query = queryOf(options.editorUrl(123, "load"))
            assertEquals(expected, query["courseUrl"])
            assertFalse("noUploadSave" in query)
        }
    }

    @Test
    fun completeTestAddressPassesThroughUnchanged() {
        for (url in listOf("$KN_ORIGIN/editor", "$KN_ORIGIN/editor/?x=1%2F2&y=3")) {
            val options = KnDemoOptions(KnSource.TEST_URL, url, landscape = true)
            assertTrue(isKnEditorUrl(url))
            assertNull(options.validationError())
            assertEquals(url, options.editorUrl(123, "load"))
        }
    }

    @Test
    fun editorRejectsAmbiguousAuthoritiesAndOtherDocuments() {
        for (url in listOf(
            "http://tanyue-kn.codemao.cn/editor/",
            "$KN_ORIGIN.example.org/editor",
            "$KN_ORIGIN@other.example.org/editor",
            "https://user@tanyue-kn.codemao.cn/editor/",
            "https://other.example.org\\@tanyue-kn.codemao.cn/editor/",
            "$KN_ORIGIN:443/editor/",
            "$KN_ORIGIN:/editor/",
            "$KN_ORIGIN/editor/../editor",
            "$KN_ORIGIN/%65ditor/",
            "$KN_ORIGIN/editor/other",
            "$KN_ORIGIN/editor/#fragment",
            "$KN_ORIGIN/editor/?x=%ZZ",
            "$KN_ORIGIN/edi\ntor/",
        )) {
            assertFalse(url, isKnEditorUrl(url))
            assertInvalid(KnSource.TEST_URL, url)
        }
    }

    @Test
    fun malformedTargetsFailBeforeNavigation() {
        for (id in listOf("", " ", "-1", "+1", "1.2", "9223372036854775808")) {
            assertInvalid(KnSource.WORK_ID, id)
        }
        for (url in listOf(
            "",
            "http://file.example.org",
            "file:///tmp/demo",
            "https:///x",
            "https://name@host.example.org",
            "https://files.example.org:99999/",
        )) {
            assertInvalid(KnSource.FILE_URL, url)
            assertInvalid(KnSource.COURSE_URL, url)
        }
    }

    private fun assertInvalid(source: KnSource, value: String) {
        val options = KnDemoOptions(source, value, landscape = false)
        assertNotNull(value, options.validationError())
        val failure = runCatching { options.editorUrl(123, "load") }.exceptionOrNull()
        assertTrue(value, failure is IllegalArgumentException)
    }

    private fun queryOf(url: String): Map<String, String> {
        assertTrue(isKnEditorUrl(url))
        return requireNotNull(URI(url).rawQuery).split('&').associate { item ->
            item.substringBefore('=') to URLDecoder.decode(item.substringAfter('='), "UTF-8")
        }
    }
}
