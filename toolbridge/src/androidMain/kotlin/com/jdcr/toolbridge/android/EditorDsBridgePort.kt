package com.jdcr.toolbridge.android

import android.webkit.WebView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.jdcr.hybrid.bridge.JsCall
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.bridge.dsbridge.DsBridgePort
import com.jdcr.toolbridge.bridge.EditorDsSession
import com.jdcr.toolbridge.bridge.EditorMethods
import com.jdcr.toolbridge.bridge.KnEditorBindings
import com.jdcr.toolbridge.bridge.editorScript
import com.jdcr.toolbridge.bridge.editorEventScript
import com.jdcr.toolbridge.bridge.invokeEditorScript
import com.jdcr.toolbridge.device.EditorDevices
import com.jdcr.toolbridge.feature.EditorEventsFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import java.net.URI
import java.util.UUID
import kotlinx.serialization.json.JsonElement

class EditorWebViewUnsupportedException : IllegalStateException("WebView 不支持安全注入编辑器桥")

/** 每个文档独占一个端口。只对指定 HTTPS 主帧开放编辑器事件，业务分发仍走 JsRouter。 */
class EditorDsBridgePort(
    private val view: WebView,
    private val origin: String,
    private val allowPage: (String) -> Boolean,
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
    private val devices: EditorDevices? = null,
    private val enableTestPanel: Boolean = false,
    private val bindings: KnEditorBindings? = null,
) : DsBridgePort {
    private val channel = "jdcr" + UUID.randomUUID().toString().replace("-", "")
    private var session: EditorDsSession? = null

    init {
        require(bindings == null || bindings.devices === devices)
        val uri = URI(origin)
        require(uri.host != null && origin == "https://${uri.host}") { "需要精确的 HTTPS 来源" }
    }

    override fun bind(onReady: (Result<Unit>) -> Unit, onCall: (JsCall) -> Unit): () -> Unit {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) throw EditorWebViewUnsupportedException()

        check(session == null)
        val origins = setOf(origin)
        val methods = bindings?.methods ?: EditorMethods(EditorEventsFeature.methods + devices?.methods.orEmpty())
        val current = EditorDsSession(onReady, onCall, logger, methods, devices?.progress)
        WebViewCompat.addWebMessageListener(view, channel, origins) { web, message, source, main, sender ->
            if (session !== current) return@addWebMessageListener
            if (!main || source.toString().removeSuffix("/") != origin || !allowPage(web.url.orEmpty()) ||
                message.type != WebMessageCompat.TYPE_STRING
            ) {
                logger.warn("dsbridge_message_rejected", "mainFrame=$main")
                return@addWebMessageListener
            }
            current.receive(message.data) { sender.postMessage(it) }
        }
        val injection = try {
            val script = editorScript(channel, current.methods, enableTestPanel, panelBottom = 58)
            WebViewCompat.addDocumentStartJavaScript(view, script, origins)
        } catch (failure: Throwable) {
            WebViewCompat.removeWebMessageListener(view, channel)
            throw failure
        }
        session = current
        logger.info("dsbridge_bound")
        return {
            session = null
            current.close()
            bindings?.close() ?: devices?.close()
            try {
                injection.remove()
            } finally {
                WebViewCompat.removeWebMessageListener(view, channel)
            }
        }
    }

    override fun callHandler(method: String, payload: JsonElement, reply: (JsReply) -> Unit): () -> Unit {
        check(allowPage(view.url.orEmpty()))
        return checkNotNull(session).callHandler(method, payload, reply) { frame, failed ->
            view.evaluateJavascript(invokeEditorScript(frame)) { sent -> if (sent != "true") failed() }
        }
    }

    override fun emitEvent(name: String, payload: JsonElement): Boolean {
        if (session == null || !enableTestPanel || !allowPage(view.url.orEmpty())) return false
        view.evaluateJavascript(editorEventScript(name) ?: return false, null)
        return true
    }
}
