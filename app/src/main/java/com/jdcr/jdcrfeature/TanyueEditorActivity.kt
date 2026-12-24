package com.jdcr.jdcrfeature

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.jdcrfeature.ui.theme.JdcrFeatureTheme
import com.jdcr.toolbridge.bridge.EditorConfigurationException
import com.jdcr.toolbridge.android.EditorWebViewUnsupportedException
import com.jdcr.toolbridge.compose.ToolBridgeSessionView
import com.jdcr.toolbridge.session.ToolBridge
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

private const val TAG = "TanyueEditorActivity"

class TanyueEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val options = intent.knDemoOptions()
        if (options == null) {
            Log.w(TAG, "editor_invalid_options")
            finish()
            return
        }
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            JdcrFeatureTheme {
                var attempt by remember { mutableIntStateOf(0) }
                key(attempt) {
                    KnEditorPage(
                        activity = this@TanyueEditorActivity,
                        options = options,
                        onReload = { attempt++ },
                        onExit = { finish() },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Log.d(TAG, "editor_start")
    }

    override fun onStop() {
        Log.d(TAG, "editor_stop")
        super.onStop()
    }

    override fun onDestroy() {
        Log.i(TAG, "editor_close")
        super.onDestroy()
    }
}

private enum class EditorAction(val label: String) { EXIT("退出"), RELOAD("重新加载") }

@Composable
private fun KnEditorPage(
    activity: ComponentActivity,
    options: KnDemoOptions,
    onReload: () -> Unit,
    onExit: () -> Unit,
) {
    var action by remember { mutableStateOf<EditorAction?>(null) }
    var bridge by remember { mutableStateOf<ToolBridge?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    BackHandler {
        if (bridge == null) onExit() else action = EditorAction.EXIT
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (failure == null) {
            val session = remember(activity, options) {
                KnEditorSession(activity, options) { action = EditorAction.EXIT }
            }
            DisposableEffect(session) {
                val lifecycle = activity.lifecycle
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> session.devices.setForeground(true)
                        Lifecycle.Event.ON_STOP -> session.devices.setForeground(false)
                        Lifecycle.Event.ON_DESTROY -> session.close()
                        else -> Unit
                    }
                }
                session.devices.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                lifecycle.addObserver(observer)
                onDispose {
                    lifecycle.removeObserver(observer)
                    session.close()
                }
            }
            ToolBridgeSessionView(
                factory = session.factory,
                request = session.request,
                modifier = Modifier.fillMaxSize().displayCutoutPadding(),
                onReady = {
                    session.devices.attach(it)
                    bridge = it
                },
                onError = {
                    bridge = null
                    failure = loadError(it)
                    Log.e(TAG, "editor_failed type=${it.javaClass.simpleName}")
                },
            )
        }
        val current = bridge
        if (current == null) {
            Surface(Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    if (failure == null) CircularProgressIndicator()
                    Text(failure ?: "正在打开 KN 作品…")
                    Row {
                        TextButton(onClick = onExit) { Text("返回") }
                        if (failure != null) Button(onClick = onReload) { Text("重试") }
                    }
                }
            }
        } else {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)) {
                EditorTestBar(current, onAction = { action = it })
            }
        }
    }
    action?.let { requested ->
        AlertDialog(
            onDismissRequest = { action = null },
            title = { Text("确认${requested.label}？") },
            text = { Text("未保存的修改会丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    action = null
                    Log.i(TAG, "editor_action action=$requested")
                    if (requested == EditorAction.EXIT) onExit() else onReload()
                }) { Text(requested.label) }
            },
            dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun EditorTestBar(bridge: ToolBridge, onAction: (EditorAction) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var querying by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 3.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "自测") }
            if (expanded) {
                TextButton(onClick = {
                    if (bridge.emitEvent("jdcr.devices")) {
                        expanded = false
                    } else {
                        Toast.makeText(context, "设备自测暂不可用", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("设备自测") }
                TextButton(enabled = !querying, onClick = {
                    querying = true
                    scope.launch {
                        try {
                            val result = bridge.callJavaScript("application.onMessage", buildJsonObject {
                                put("name", "last_work_change_time")
                            })
                            Toast.makeText(context, changeTimeLabel(result), Toast.LENGTH_LONG).show()
                        } finally {
                            querying = false
                        }
                    }
                }) { Text(if (querying) "查询中…" else "作品修改时间") }
                EditorAction.entries.forEach { item ->
                    TextButton(onClick = { onAction(item) }) { Text(item.label) }
                }
            }
        }
    }
}

private fun loadError(error: Throwable): String = when {
    error is EditorConfigurationException -> "作品打开失败，CONFIG_SDK 返回 ${error.status}"
    error is EditorWebViewUnsupportedException -> "请更新系统 WebView 后再打开作品"
    error.message == "网页启动超时" -> "等待编辑器 CONFIG_SDK 超时，请检查网络后重试"
    else -> "编辑器加载失败，请检查网络或打开参数"
}

internal fun changeTimeLabel(reply: JsReply): String {
    if (reply is JsReply.Failure) return "调用失败，错误码 ${reply.code}"
    val result = (reply as JsReply.Success).value as? JsonObject ?: return "回包格式异常"
    val status = (result["status"] as? JsonPrimitive)?.intOrNull ?: return "回包格式异常"
    if (status != 2000) return "查询失败，状态码 $status"
    val body = result["body"] as? JsonObject ?: return "回包格式异常"
    if ((body["success"] as? JsonPrimitive)?.booleanOrNull == false) return "作品修改时间查询失败"
    val time = (body["time"] as? JsonPrimitive)?.longOrNull ?: return "未收到作品修改时间"
    return if (time == 0L) "作品尚未修改" else "作品修改时间 ${DateFormat.getDateTimeInstance().format(Date(time))}"
}
