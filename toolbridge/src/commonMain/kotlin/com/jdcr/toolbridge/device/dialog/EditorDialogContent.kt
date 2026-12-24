package com.jdcr.toolbridge.device.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val ink = Color(0xFF192846)
private val accent = Color(0xFF3849B7)
private val fieldShape = RoundedCornerShape(10.dp)
private val inputStyle = TextStyle(color = ink, fontSize = 17.sp)
private val fieldLines = TextFieldLineLimits.MultiLine(maxHeightInLines = 3)
private val field = Modifier.background(Color.White, fieldShape)
    .border(1.dp, Color(0xFFD0D8F0), fieldShape).padding(12.dp)

/** 系统模态容器承载同一份表单。标题和完成按钮保持可见，键盘上方可滚动。 */
@Composable
internal fun EditorDialogContent(dialog: EditorDialog) {
    val form = dialog.form
    val list = form as? ListForm
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().background(Color(0xFFF5F7FC)).safeDrawingPadding().imePadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Action("取消", enabled = !dialog.submitting, onClick = dialog::cancel)
            BasicText(
                text = if (list == null) "编辑文本" else list.name.ifBlank { "编辑列表" } + " · " + list.rows.size,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = inputStyle,
            )
            if (list != null) {
                Action("添加一项", enabled = list.rows.size < ListForm.MAX_ROWS) {
                    list.appendRow()
                    scope.launch { if (list.rows.isNotEmpty()) listState.scrollToItem(list.rows.lastIndex) }
                }
            }
            Action(if (dialog.submitting) "校验中" else "完成", selected = true, enabled = !dialog.submitting,
                onClick = dialog::submit)
        }
        dialog.error?.let {
            BasicText(it, style = TextStyle(color = Color(0xFFA32133), fontSize = 14.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when (form) {
            is TextForm -> InputFields(form, !dialog.submitting)
            is ListForm -> LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (form.rows.isEmpty()) item {
                    BasicText("列表为空，点「添加一项」开始编辑。", style = inputStyle)
                }
                itemsIndexed(form.rows, key = { _, row -> row.key }) { index, row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText((index + 1).toString(), style = inputStyle)
                        BasicTextField(
                            state = row.input,
                            modifier = Modifier.weight(1f).then(field),
                            textStyle = inputStyle,
                            lineLimits = fieldLines,
                        )
                        Action("删除") { form.rows.remove(row) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InputFields(form: TextForm, enabled: Boolean) {
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().then(field)) {
            if (form.input.text.isEmpty()) {
                BasicText(form.hint, style = inputStyle.copy(color = Color(0xFF7484A5)), maxLines = 1)
            }
            BasicTextField(
                state = form.input,
                readOnly = !enabled,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = inputStyle,
                lineLimits = fieldLines,
            )
        }
        form.groups.forEach { group ->
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(group.title, style = inputStyle)
                group.options.forEach { option ->
                    Action(option.label, option == group.selected, enabled && option.enabled) { group.select(option) }
                }
            }
            if (group.extras.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.extras.forEach { option ->
                        Action(option.label, option == group.extra, enabled && group.canUseExtras && option.enabled) {
                            group.toggle(option)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun Action(label: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val background = if (selected) accent else Color(0xFFE5EAFB)
    val color = when {
        !enabled -> Color(0xFF7A829A)
        selected -> Color.White
        else -> accent
    }
    BasicText(
        text = label,
        modifier = Modifier.background(background, fieldShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        style = TextStyle(color = color, fontSize = 15.sp),
    )
}
