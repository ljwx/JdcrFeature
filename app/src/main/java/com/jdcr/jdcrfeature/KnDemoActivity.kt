package com.jdcr.jdcrfeature

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jdcr.jdcrfeature.ui.theme.JdcrFeatureTheme

private const val EXTRA_SOURCE = "kn.source"
private const val EXTRA_VALUE = "kn.value"
private const val EXTRA_LANDSCAPE = "kn.landscape"

internal fun Intent.knDemoOptions(): KnDemoOptions? {
    val sourceName = getStringExtra(EXTRA_SOURCE)
    val source = KnSource.entries.firstOrNull { it.name == sourceName } ?: return null
    val value = getStringExtra(EXTRA_VALUE) ?: return null
    return KnDemoOptions(source, value, getBooleanExtra(EXTRA_LANDSCAPE, false))
        .takeIf { it.validationError() == null }
}

class KnDemoActivity : ComponentActivity() {
    private var opening by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JdcrFeatureTheme {
                KnDemoForm(opening = opening, onBack = { finish() }, onOpen = ::openEditor)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        opening = false
    }

    private fun openEditor(options: KnDemoOptions) {
        if (opening) return
        opening = true
        Log.i("KnDemoActivity", "editor_open source=${options.source} landscape=${options.landscape}")
        startActivity(
            Intent(this, TanyueEditorActivity::class.java)
                .putExtra(EXTRA_SOURCE, options.source.name)
                .putExtra(EXTRA_VALUE, options.value)
                .putExtra(EXTRA_LANDSCAPE, options.landscape)
        )
    }
}

@Composable
private fun KnDemoForm(opening: Boolean, onBack: () -> Unit, onOpen: (KnDemoOptions) -> Unit) {
    var source by rememberSaveable { mutableStateOf(KnSource.WORK_ID) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    val workId = rememberSaveable { mutableStateOf("0") }
    val fileUrl = rememberSaveable { mutableStateOf("") }
    val courseUrl = rememberSaveable { mutableStateOf("") }
    val testUrl = rememberSaveable { mutableStateOf("") }
    val input = when (source) {
        KnSource.WORK_ID -> workId
        KnSource.FILE_URL -> fileUrl
        KnSource.COURSE_URL -> courseUrl
        KnSource.TEST_URL -> testUrl
    }
    val hint = when (source) {
        KnSource.WORK_ID -> "填 0 新建作品，或输入已有作品的 ID"
        KnSource.FILE_URL -> "填写 .bcmkn 作品文件的 HTTPS 链接"
        KnSource.COURSE_URL -> "填写包含课程参数的 HTTPS 链接"
        KnSource.TEST_URL -> "仅支持 $KN_ORIGIN/editor/，舞台方向以链接参数为准"
    }
    var error by rememberSaveable(source) { mutableStateOf<String?>(null) }

    Scaffold { padding ->
        Column(
            Modifier.padding(padding).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("探月 KN", style = MaterialTheme.typography.headlineMedium)
                    TextButton(onClick = onBack) { Text("返回") }
                }
                Text("作品来源", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    Row {
                        Option("作品 ID", source == KnSource.WORK_ID) { source = KnSource.WORK_ID }
                        Option("作品文件", source == KnSource.FILE_URL) { source = KnSource.FILE_URL }
                    }
                    Row {
                        Option("课程链接", source == KnSource.COURSE_URL) { source = KnSource.COURSE_URL }
                        Option("完整链接", source == KnSource.TEST_URL) { source = KnSource.TEST_URL }
                    }
                }
                key(source) {
                    val isId = source == KnSource.WORK_ID
                    OutlinedTextField(
                        value = input.value,
                        onValueChange = {
                            input.value = it
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (isId) "作品 ID" else "HTTPS 链接") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isId) KeyboardType.Number else KeyboardType.Uri
                        ),
                        singleLine = isId,
                        maxLines = if (isId) 1 else 4,
                        isError = error != null,
                        supportingText = { Text(error ?: hint) },
                    )
                }
                if (source != KnSource.TEST_URL) {
                    HorizontalDivider()
                    Text("舞台方向", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.selectableGroup()) {
                        Option("竖屏", !landscape) { landscape = false }
                        Option("横屏", landscape) { landscape = true }
                    }
                }
                Button(
                    onClick = {
                        val options = KnDemoOptions(
                            source = source,
                            value = input.value.trim(),
                            landscape = source != KnSource.TEST_URL && landscape,
                        )
                        error = options.validationError()
                        if (error == null) onOpen(options)
                    },
                    enabled = !opening,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(if (opening) "正在打开…" else "打开 Kn 作品") }
            }
        }
    }
}

@Composable
private fun RowScope.Option(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
