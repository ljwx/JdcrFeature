package com.jdcr.jdcrfeature

import android.content.Context
import android.os.SystemClock
import android.webkit.WebSettings
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.ComponentActivity
import com.jdcr.hybrid.android.engine.SystemWebEngine
import com.jdcr.hybrid.bridge.dsbridge.DsBridgeTransport
import com.jdcr.hybrid.core.HybridBackend
import com.jdcr.toolbridge.android.EditorDsBridgePort
import com.jdcr.toolbridge.android.ToolBridgeAndroidFactory
import com.jdcr.toolbridge.android.createAndroidEditorDevices
import com.jdcr.toolbridge.device.EditorDevices
import com.jdcr.toolbridge.android.feature.androidKnSyncValues
import com.jdcr.toolbridge.bridge.KnEditorBindings
import com.jdcr.toolbridge.feature.KnWorkContext
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import java.util.UUID

/** 每次打开或重试重新生成参数和路由。Activity 只负责页面交互，WebView 由 CMP 会话持有。 */
internal class KnEditorSession(activity: ComponentActivity, options: KnDemoOptions, onExit: () -> Unit) {
    private val startTime = System.currentTimeMillis()
    private val started = SystemClock.elapsedRealtime()
    private val traceId = UUID.randomUUID().toString()
    private val logger = ToolBridgeLogger { level, event, details, error ->
        val elapsed = SystemClock.elapsedRealtime() - started
        defaultToolBridgeLogger.log(level, event, "traceId=$traceId elapsedMs=$elapsed ${details.orEmpty()}", error)
    }
    val devices = createAndroidEditorDevices(activity, logger)
    private val bindings = KnEditorBindings(
        url = options.editorUrl(startTime, traceId),
        startTimeMs = startTime,
        devices = devices,
        onExitRequest = onExit,
        platformName = "Android",
        safeAreaTop = {
            val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
            val top = insets?.getInsets(WindowInsetsCompat.Type.displayCutout())?.top ?: 0
            top.toDouble() / activity.resources.displayMetrics.density
        },
        onNotice = { Toast.makeText(activity.applicationContext, it, Toast.LENGTH_SHORT).show() },
        syncValues = androidKnSyncValues(activity, logger),
        logger = logger,
        includePlaceholders = true,
        enableSessionFiles = true,
        workContext = KnWorkContext(newWorkMode = false),
    )
    fun close() = bindings.close()
    val request = bindings.request
    val factory = ToolBridgeAndroidFactory(
        context = activity.applicationContext,
        configuration = bindings.configuration,
        createBackend = { createKnBackend(it, logger, devices, bindings) },
    )
}

private fun createKnBackend(
    context: Context,
    logger: ToolBridgeLogger,
    devices: EditorDevices,
    bindings: KnEditorBindings,
): HybridBackend {
    val engine = SystemWebEngine(
        context = context,
        allowNavigation = ::isKnEditorUrl,
    ) {
        javaScriptEnabled = true
        domStorageEnabled = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        allowFileAccess = false
        allowContentAccess = false
        blockNetworkLoads = false
        // 真实 KN 页面通过这个标识选择与旧 SDK 兼容的通信协议。
        userAgentString += " CodemaoTools/3.29.2"
    }
    return HybridBackend(
        engine = engine,
        createTransport = {
            DsBridgeTransport(
                EditorDsBridgePort(
                    view = engine.view,
                    origin = KN_ORIGIN,
                    allowPage = ::isKnEditorUrl,
                    logger = logger,
                    devices = devices,
                    enableTestPanel = true,
                    bindings = bindings,
                ),
            )
        },
        allowRequest = { request ->
            request == bindings.request && isKnEditorUrl(request.url)
        },
    )
}
