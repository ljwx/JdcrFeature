@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.jdcr.toolbridge.device.dialog

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.TextRange
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.device.deviceResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorDialogFeatureTest {
    private val dialogs = mutableListOf<EditorDialog>()
    private val messages = mutableListOf<JsonObject>()
    private val accepted = { deviceResult(body = json("""{"success":true}""")) }
    private var validate: suspend () -> JsReply = { accepted() }
    private var dismissed = 0
    private lateinit var feature: EditorDialogFeature
    private lateinit var handlers: ToolBridgeHandlerRegistry

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        feature = EditorDialogFeature(::show) { message ->
            messages += message
            validate()
        }
        handlers = ToolBridgeHandlerRegistry.Builder().also(feature::install).build()
    }

    @AfterTest
    fun clear() {
        feature.close()
        Dispatchers.resetMain()
    }

    private fun show(dialog: EditorDialog): () -> Unit {
        dialogs += dialog
        return { dismissed++ }
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun opensImmediatelyThenValidatesAndRetainsRejectedDraft() = runTest {
        val input = json("""{"contentText":"原文","maxTextLength":2,"notSelectAll":true}""")
        val ack = handlers.dispatch(EditorDialogFeature.INPUT, input)
        assertEquals(deviceResult(), ack)
        assertTrue(messages.isEmpty())
        val dialog = dialogs.single()
        val form = assertIs<TextForm>(dialog.form)
        assertEquals(TextRange(2), form.input.selection)
        form.input.setTextAndPlaceCursorAtEnd("abc文字")
        dialog.submit()
        assertTrue(messages.isEmpty())
        form.input.setTextAndPlaceCursorAtEnd("ab字")
        validate = { deviceResult(body = json("""{"success":false,"message":"重名"}""")) }
        dialog.submit()
        dialog.submit()
        runCurrent()
        assertEquals("重名", dialog.error)
        assertEquals("ab字", form.input.text.toString())
        assertEquals(0, dismissed)
        assertEquals(
            json("""{"name":"completeText","payload":{"text":"ab字","typeArray":[]}}"""),
            messages.single(),
        )
        validate = { accepted() }
        form.input.setTextAndPlaceCursorAtEnd("1234")
        dialog.submit()
        runCurrent()
        dialog.cancel()
        assertEquals(2, messages.size)
        assertEquals(1, dismissed)
    }

    @Test
    fun configArrayKeepsTypeStyleAndOnlyEnabledGlobalSubtypes() = runTest {
        val input = json("""
            {"typeArray":[
              {"type":"name","configArray":[]},
              {"type":"type","configArray":[{"type":"globalVariable"},{"type":"actorVariable"}],
               "subConfigCheckBoxArray":[{"type":"public","totalCount":1,"currentCount":1},{"type":"private"}]},
              {"type":"style","configArray":[{"type":"default"},{"type":"coin"}]}
            ]}
        """)
        handlers.dispatch(EditorDialogFeature.CONFIG_ARRAY, input)
        val dialog = dialogs.single()
        val form = assertIs<TextForm>(dialog.form)
        val group = form.groups.first()
        group.toggle(group.extras.first())
        assertNull(group.extra)
        group.toggle(group.extras.last())
        group.select(group.options.last())
        assertNull(group.extra)
        assertFalse(group.canUseExtras)
        group.select(group.options.first())
        group.toggle(group.extras.last())
        form.groups.last().select(form.groups.last().options.last())
        form.input.setTextAndPlaceCursorAtEnd("分数")
        dialog.submit()
        runCurrent()
        assertEquals(
            json("""
              {"name":"completeText","payload":{"text":"分数","typeArray":[
                {"type":"type","configType":"globalVariable","subConfigType":"private"},
                {"type":"style","configType":"coin"}
              ]}}
            """),
            messages.single(),
        )
        assertEquals(1, dismissed)
    }

    @Test
    fun singleConfigReplyAndCancellationUseSeparateMessages() = runTest {
        handlers.dispatch(EditorDialogFeature.CONFIG, json("""{"type":"list"}"""))
        val first = dialogs.single()
        val form = assertIs<TextForm>(first.form)
        form.input.setTextAndPlaceCursorAtEnd("水果")
        form.groups.single().apply { select(options.last()) }
        first.submit()
        runCurrent()
        assertEquals(json("""{"text":"水果","type":"actorList"}"""), messages.first()["payload"])
        handlers.dispatch(EditorDialogFeature.INPUT, json("{}"))
        val second = dialogs.last()
        second.cancel()
        second.cancel()
        runCurrent()
        assertEquals(json("""{"name":"completeText","payload":{"type":"cancel"}}"""), messages.last())
        assertEquals(2, messages.size)
        assertEquals(2, dismissed)
    }

    @Test
    fun listReturnsOneResultAndBlocksOtherDialogs() = runTest {
        val pending = async { handlers.dispatch(EditorDialogFeature.LIST, json("""{"list":["一",2,"一"]}""")) }
        runCurrent()
        val dialog = dialogs.single()
        val form = assertIs<ListForm>(dialog.form)
        assertFalse(pending.isCompleted)
        assertEquals(deviceResult(10000), handlers.dispatch(EditorDialogFeature.INPUT, json("{}")))
        val retained = form.rows[2]
        retained.input.setTextAndPlaceCursorAtEnd("新")
        form.rows.removeAt(0)
        form.appendRow()
        assertTrue(form.rows[1] === retained)
        assertTrue(form.rows[2].key > retained.key)
        dialog.submit()
        dialog.cancel()
        assertEquals(deviceResult(body = json("""{"type":"","list":["2","新",""]}""")), pending.await())
        assertTrue(messages.isEmpty())
        assertEquals(1, dismissed)
    }

    @Test
    fun listCancelAndCoroutineCancellationReleaseTheModal() = runTest {
        val first = async { handlers.dispatch(EditorDialogFeature.LIST, json("{}")) }
        runCurrent()
        dialogs.single().cancel()
        assertEquals(deviceResult(body = json("""{"type":"cancel"}""")), first.await())
        val second = async { handlers.dispatch(EditorDialogFeature.LIST, json("{}")) }
        runCurrent()
        second.cancelAndJoin()
        assertEquals(2, dismissed)
        assertEquals(ToolBridgeReply.invalidPayload(),
            handlers.dispatch(EditorDialogFeature.LIST, json("""{"list":[{}]}""")))
        assertTrue(messages.isEmpty())
    }

    @Test
    fun stopAndCloseDoNotLetOldValidationDismissAnotherDialog() = runTest {
        val validation = CompletableDeferred<JsReply>()
        validate = { validation.await() }
        handlers.dispatch(EditorDialogFeature.INPUT, json("{}"))
        dialogs.single().submit()
        runCurrent()
        feature.stop()
        handlers.dispatch(EditorDialogFeature.INPUT, json("{}"))
        validation.complete(accepted())
        runCurrent()
        assertEquals(1, dismissed)
        assertEquals(1, messages.size)
        feature.stop()
        runCurrent()
        assertEquals(json("""{"type":"cancel"}"""), messages.last()["payload"])
        assertEquals(2, dismissed)
        handlers.dispatch(EditorDialogFeature.INPUT, json("{}"))
        feature.close()
        runCurrent()
        assertEquals(3, dismissed)
        assertEquals(2, messages.size)
        assertEquals(deviceResult(10000), handlers.dispatch(EditorDialogFeature.INPUT, json("{}")))
    }

    @Test
    fun interruptedValidationUnlocksTheDraftWithoutAutomaticResubmission() = runTest {
        validate = { throw kotlinx.coroutines.CancellationException("interrupted") }
        handlers.dispatch(EditorDialogFeature.INPUT, json("""{"contentText":"原文"}"""))
        val dialog = dialogs.single()
        dialog.submit()
        runCurrent()
        assertFalse(dialog.submitting)
        assertEquals(1, messages.size)
        assertEquals(0, dismissed)
        assertEquals("原文", assertIs<TextForm>(dialog.form).input.text.toString())
        validate = { accepted() }
        dialog.submit()
        runCurrent()
        assertEquals(2, messages.size)
        assertEquals(1, dismissed)
    }
}
