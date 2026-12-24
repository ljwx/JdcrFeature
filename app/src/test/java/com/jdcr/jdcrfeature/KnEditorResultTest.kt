package com.jdcr.jdcrfeature

import com.jdcr.hybrid.bridge.JsReply
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class KnEditorResultTest {
    @Test
    fun newWorkAndEditedWorkUseTheReturnedTime() {
        assertEquals("作品尚未修改", label("""{"status":2000,"body":{"success":true,"time":0}}"""))
        assertEquals(true, label("""{"status":2000,"body":{"time":1700000000000}}""").startsWith("作品修改时间 "))
    }

    @Test
    fun failedAndIncompleteResultsDoNotDisplaySuccess() {
        assertEquals("调用失败，错误码 50001", changeTimeLabel(JsReply.Failure("50001", "secret")))
        assertEquals("查询失败，状态码 31615", label("""{"status":31615,"body":{"time":0}}"""))
        assertEquals("作品修改时间查询失败", label("""{"status":2000,"body":{"success":false,"time":0}}"""))
        assertEquals("回包格式异常", label("""{"body":{"time":0}}"""))
        assertEquals("未收到作品修改时间", label("""{"status":2000,"body":{}}"""))
    }

    private fun label(raw: String) = changeTimeLabel(JsReply.Success(Json.parseToJsonElement(raw)))
}
