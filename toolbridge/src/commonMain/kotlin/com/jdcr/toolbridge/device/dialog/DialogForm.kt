package com.jdcr.toolbridge.device.dialog

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.text.TextRange
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal sealed interface DialogForm

internal class ListRow(val key: Int, text: String) {
    val input = TextFieldState(text)
}

internal class ListForm(val name: String, initial: List<String>) : DialogForm {
    val rows = initial.mapIndexed(::ListRow).toMutableStateList()
    private var nextKey = rows.size

    fun appendRow() {
        if (rows.size < MAX_ROWS) rows += ListRow(nextKey++, "")
    }

    fun result() = buildJsonObject {
        put("type", "")
        put("list", JsonArray(rows.map { JsonPrimitive(it.input.text.toString()) }))
    }

    companion object { const val MAX_ROWS = 1000 }
}

internal class TextForm(
    initial: String,
    selectAll: Boolean,
    val hint: String,
    val maxLength: Int?,
    val groups: List<OptionGroup>,
    private val singleConfig: Boolean,
) : DialogForm {
    val input = TextFieldState(
        initialText = initial,
        initialSelection = if (selectAll) TextRange(0, initial.length) else TextRange(initial.length),
    )

    // 沿用旧输入框的长度单位。可打印 ASCII 计半个，其余按 UTF-16 单元计一个。
    fun validLength(): Boolean {
        val max = maxLength ?: return true
        val value = input.text
        return value.length.toLong() + value.count { it !in ' '..'~' } <= 2L * max
    }

    fun result() = buildJsonObject {
        put("text", input.text.toString())
        if (singleConfig) {
            groups.firstOrNull()?.let { put("type", it.selected.value) }
        } else {
            put("typeArray", JsonArray(groups.map { group ->
                buildJsonObject {
                    put("type", group.type)
                    put("configType", group.selected.value)
                    group.extra?.let { put("subConfigType", it.value) }
                }
            }))
        }
    }
}

internal data class Option(val value: String, val label: String, val enabled: Boolean = true)

internal class OptionGroup(
    val type: String,
    val title: String,
    val options: List<Option>,
    val extras: List<Option>,
) {
    var selected by mutableStateOf(options.first())
        private set
    var extra by mutableStateOf<Option?>(null)
        private set

    val canUseExtras get() = selected.value.startsWith("global", ignoreCase = true)

    fun select(option: Option) {
        if (option == selected) return
        selected = option
        extra = null
    }

    fun toggle(option: Option) {
        if (canUseExtras && option.enabled) extra = option.takeUnless { it == extra }
    }
}

internal fun parseDialog(method: String, payload: JsonObject): DialogForm? {
    if (method == EditorDialogFeature.LIST) {
        val entries = payload.array("list") ?: return null
        if (entries.size > ListForm.MAX_ROWS) return null
        val values = entries.map { (it as? JsonPrimitive)?.contentOrNull ?: return null }
        return ListForm(payload.text("name").orEmpty(), values)
    }
    val limit = when (val max = payload["maxTextLength"]) {
        null, JsonNull -> null
        else -> (max as? JsonPrimitive)?.intOrNull ?: return null
    }
    val groups = when (method) {
        EditorDialogFeature.INPUT -> emptyList()
        EditorDialogFeature.CONFIG_ARRAY -> {
            val tabs = payload.array("typeArray") ?: return null
            val parsed = mutableListOf<OptionGroup>()
            for (entry in tabs) {
                val tab = entry as? JsonObject ?: return null
                val choices = tab.options("configArray") ?: return null
                if (choices.isEmpty()) continue
                val type = tab.text("type") ?: return null
                val extras = tab.options("subConfigCheckBoxArray") ?: return null
                parsed += OptionGroup(type, tab.text("title") ?: type, choices, extras)
            }
            parsed.ifEmpty { legacyChoices(payload, defaults = false) ?: return null }
        }
        else -> legacyChoices(payload, defaults = true) ?: return null
    }
    if (payload["contentText"]?.let { it !is JsonPrimitive } == true) return null
    return TextForm(
        initial = payload.text("contentText").orEmpty(),
        selectAll = payload.flag("notSelectAll") != true,
        hint = payload.text("hintText").orEmpty(),
        maxLength = limit?.takeIf { it > 0 },
        groups = groups,
        singleConfig = method == EditorDialogFeature.CONFIG,
    )
}

private fun legacyChoices(payload: JsonObject, defaults: Boolean): List<OptionGroup>? {
    val supplied = payload.options("configArray") ?: return null
    val options = when {
        supplied.isNotEmpty() -> supplied
        !defaults -> return emptyList()
        payload.text("type") == "list" -> listOf(Option("globalList", "全局列表"), Option("actorList", "角色列表"))
        else -> listOf(Option("globalVariable", "全局变量"), Option("actorVariable", "角色变量"))
    }
    return listOf(OptionGroup("type", "类别", options, emptyList()))
}

private fun JsonObject.options(key: String): List<Option>? = array(key)?.map {
    val item = it as? JsonObject ?: return null
    val type = item.text("type") ?: return null
    val total = (item["totalCount"] as? JsonPrimitive)?.intOrNull
    val count = (item["currentCount"] as? JsonPrimitive)?.intOrNull ?: 0
    Option(
        value = type,
        label = item.text("title") ?: item.text("text") ?: type,
        enabled = item.flag("enable") != false && (total == null || count < total),
    )
}

private fun JsonObject.array(key: String): List<JsonElement>? = when (val value = this[key]) {
    null, JsonNull -> emptyList()
    else -> value as? JsonArray
}

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
