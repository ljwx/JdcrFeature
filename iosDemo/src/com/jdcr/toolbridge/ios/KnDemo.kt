@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.toolbridge.bridge.EditorConfigurationException
import com.jdcr.toolbridge.compose.ToolBridgeSessionView
import com.jdcr.toolbridge.bridge.KnEditorBindings
import com.jdcr.toolbridge.feature.KnWorkContext
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.session.ToolBridge
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIViewController
import kotlin.native.Platform
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource

/** 独立的探月 KN 自测入口。每次打开、重试都创建新的文档和设备会话。 */
public fun knEditorDemoController(): UIViewController = ComposeUIViewController {
    var attempt by remember { mutableIntStateOf(0) }
    var ended by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).safeDrawingPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (ended || failure != null) {
            BasicText(failure ?: "已退出 KN 编辑器")
            DemoButton(if (ended) "新建作品" else "重试") {
                failure = null
                ended = false
                attempt++
            }
        } else {
            key(attempt) {
                KnEditor(onExit = { ended = true }, onFailure = { failure = it })
            }
        }
    }
}

private class KnDemoSession(presenter: UIViewController, onNotice: (String) -> Unit, onExit: () -> Unit) {
    private val startTime = Clock.System.now().toEpochMilliseconds()
    private val started = TimeSource.Monotonic.markNow()
    private val traceId = NSUUID().UUIDString
    val logger = ToolBridgeLogger { level, event, message, error ->
        defaultToolBridgeLogger.log(level, event, "traceId=$traceId elapsedMs=${started.elapsedNow().inWholeMilliseconds} ${message.orEmpty()}", error)
    }
    val devices = createIosEditorDevices(presenter, logger)
    private val bindings = KnEditorBindings(
        url = "https://tanyue-kn.codemao.cn/editor/?workId=0&toolType=TANYUE_KN&appId=1&signature=123456" +
            "&playerType=1&toolMode=normal&start_time=$startTime&api_env=production&traceId=$traceId",
        startTimeMs = startTime,
        devices = devices,
        onExitRequest = onExit,
        platformName = "iOS",
        safeAreaTop = { presenter.view.safeAreaInsets.useContents { top } },
        onNotice = onNotice,
        logger = logger,
        includePlaceholders = true,
        enableSessionFiles = true,
        workContext = KnWorkContext(newWorkMode = false),
    )
    fun close() = bindings.close()
    val request = bindings.request
    val factory = ToolBridgeIosFactory(
        configuration = bindings.configuration,
        createBackend = { iosKnBackend(request, devices, logger, enableTestPanel = true, bindings = bindings) },
    )
}

@Composable
private fun KnEditor(onExit: () -> Unit, onFailure: (String) -> Unit) {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    var confirmingExit by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<ToolBridge?>(null) }
    var querying by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在打开 KN 作品…") }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2200)
            notice = null
        }
    }
    val session = remember(presenter) {
        KnDemoSession(presenter, onNotice = { notice = it }) { confirmingExit = true }
    }
    DisposableEffect(session) {
        val center = NSNotificationCenter.defaultCenter
        val queue = NSOperationQueue.mainQueue
        val background = center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, queue) {
            session.devices.setForeground(false)
        }
        val active = center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, queue) {
            session.devices.setForeground(true)
        }
        onDispose {
            center.removeObserver(background)
            center.removeObserver(active)
            session.close()
        }
    }

    fun query(bridge: ToolBridge) {
        if (querying) return
        querying = true
        scope.launch {
            try {
                status = queryLastChange(bridge, session.logger)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                status = "查询失败，可重试"
            } finally {
                querying = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ToolBridgeSessionView(
            factory = session.factory,
            request = session.request,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onReady = { bridge ->
                session.devices.attach(bridge)
                current = bridge
                status = "KN 编辑器已连接"
                if (Platform.isDebugBinary && NSProcessInfo.processInfo.environment["SIMULATOR_UDID"] != null) {
                    query(bridge)
                }
            },
            onError = { error ->
                session.logger.error("ios_kn_session_failed", error = error)
                onFailure(if (error is EditorConfigurationException) "作品打开失败，状态码 ${error.status}" else "编辑器加载失败")
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                if (confirmingExit) "退出会丢失未保存的修改" else notice ?: status,
                modifier = Modifier.weight(1f),
                style = TextStyle(color = Color(0xFF24304B), fontSize = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirmingExit) {
                    DemoButton("取消") { confirmingExit = false }
                    DemoButton("确认退出", onExit)
                } else {
                    current?.let { bridge ->
                        DemoButton("设备自测") {
                            if (!bridge.emitEvent("jdcr.devices")) status = "设备自测暂不可用"
                        }
                        DemoButton(if (querying) "查询中…" else "作品修改时间") { query(bridge) }
                    }
                    DemoButton("退出") { confirmingExit = true }
                }
            }
        }
    }
}

@Composable
private fun DemoButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.background(Color(0xFF4738BF), RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        BasicText(label, style = TextStyle(color = Color.White, fontSize = 14.sp))
    }
}

private suspend fun queryLastChange(bridge: ToolBridge, logger: ToolBridgeLogger): String {
    val reply = bridge.callJavaScript("application.onMessage", buildJsonObject { put("name", "last_work_change_time") })
    val result = (reply as? JsReply.Success)?.value as? JsonObject
    val status = (result?.get("status") as? JsonPrimitive)?.intOrNull
    logger.info("ios_kn_query", "status=$status")
    if (status != 2000) return if (status == null) "查询失败" else "查询失败，状态码 $status"
    val body = result["body"] as? JsonObject ?: return "回包格式异常"
    if ((body["success"] as? JsonPrimitive)?.booleanOrNull == false) return "查询失败"
    val time = (body["time"] as? JsonPrimitive)?.longOrNull ?: return "未收到修改时间"
    return if (time == 0L) "作品尚未修改" else "修改于 ${Instant.fromEpochMilliseconds(time)}"
}
