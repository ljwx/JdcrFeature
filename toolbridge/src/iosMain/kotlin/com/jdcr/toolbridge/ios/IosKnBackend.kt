@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.ios

import com.jdcr.hybrid.bridge.JsCall
import com.jdcr.hybrid.bridge.JsReply
import com.jdcr.hybrid.bridge.dsbridge.DsBridgePort
import com.jdcr.hybrid.bridge.dsbridge.DsBridgeTransport
import com.jdcr.hybrid.core.HybridBackend
import com.jdcr.hybrid.document.PageRequest
import com.jdcr.hybrid.engine.NavigationListener
import com.jdcr.hybrid.ios.IosViewEngine
import com.jdcr.toolbridge.bridge.EditorDsSession
import com.jdcr.toolbridge.bridge.EditorMethods
import com.jdcr.toolbridge.bridge.KnEditorBindings
import com.jdcr.toolbridge.bridge.editorEventScript
import com.jdcr.toolbridge.bridge.editorScript
import com.jdcr.toolbridge.bridge.invokeEditorScript
import com.jdcr.toolbridge.device.EditorDevices
import com.jdcr.toolbridge.feature.EditorEventsFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.objcPtr
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import platform.CoreGraphics.CGRectMake
import platform.Foundation.*
import platform.WebKit.*
import platform.darwin.NSObject

private const val HOST = "tanyue-kn.codemao.cn"
private const val CHANNEL = "jdcrKn"

/** 每轮使用一个 WKWebView。保留 jdcrhybrid 的文档、租约、超时和路由所有权。 */
fun iosKnBackend(
    request: PageRequest,
    devices: EditorDevices,
    logger: ToolBridgeLogger,
    enableTestPanel: Boolean = false,
    bindings: KnEditorBindings? = null,
): HybridBackend {
    check(NSThread.isMainThread)
    val url = requireNotNull(NSURL.URLWithString(request.url))
    require(bindings == null || (bindings.devices === devices && bindings.request == request))
    val methods = bindings?.methods ?: EditorMethods(EditorEventsFeature.methods + devices.methods)
    require(request.bridgeEnable && request.allowedMethods == methods.names)
    require(url.scheme == "https" && url.host == HOST && url.user == null && url.password == null &&
        url.port == null && url.fragment == null && url.absoluteString == request.url &&
        request.url.substringBefore('?') in setOf("https://$HOST/editor/", "https://$HOST/editor"))
    val engine = KnWebView(url, devices, logger, enableTestPanel, methods) {
        bindings?.close() ?: devices.close()
    }
    return HybridBackend(engine, { DsBridgeTransport(engine) }, { it == request })
}

/** iOS 内建 MessageTransport 只安装 JdcrNative，KN 需要在文档启动前额外安装 DSBridge。 */
private class KnWebView(
    private val target: NSURL,
    private val devices: EditorDevices,
    private val logger: ToolBridgeLogger,
    private val enableTestPanel: Boolean,
    private val methods: EditorMethods,
    private val closeSession: () -> Unit,
) : IosViewEngine, DsBridgePort {
    private val scripts = WKUserContentController()
    override val view = WKWebView(
        frame = CGRectMake(0.0, 0.0, 0.0, 0.0),
        configuration = WKWebViewConfiguration().apply {
            userContentController = scripts
            applicationNameForUserAgent = "CodemaoTools/3.29.2"
            allowsInlineMediaPlayback = true
        },
    )
    private val expected = requireNotNull(target.absoluteString)
    private var session: EditorDsSession? = null
    private var listener: NavigationListener? = null
    private var invalidated: (() -> Unit)? = null
    private var accepted = false
    private var committed = false

    override fun bind(onReady: (Result<Unit>) -> Unit, onCall: (JsCall) -> Unit): () -> Unit {
        check(!accepted && session == null)
        val current = EditorDsSession(onReady, onCall, logger, methods, devices.progress)
        val source = """
            if (location.origin === "https://$HOST" && /^\/editor\/?$/.test(location.pathname)) {
                window.$CHANNEL = {postMessage: raw => window.webkit.messageHandlers.$CHANNEL.postMessage(raw)};
                ${editorScript(CHANNEL, current.methods, testPanel = enableTestPanel)}
            }
        """.trimIndent()
        scripts.addUserScript(WKUserScript(source, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, true))
        scripts.addScriptMessageHandler(delegate, CHANNEL)
        session = current
        logger.info("dsbridge_bound")
        return { unbind() }
    }

    private fun unbind() {
        val current = session ?: return
        session = null
        scripts.removeScriptMessageHandlerForName(CHANNEL)
        scripts.removeAllUserScripts()
        current.close()
        closeSession()
    }

    private fun validPage() = committed && view.URL?.absoluteString == expected && session != null

    override fun callHandler(method: String, payload: JsonElement, reply: (JsReply) -> Unit): () -> Unit {
        check(validPage())
        return checkNotNull(session).callHandler(method, payload, reply) { frame, failed ->
            view.evaluateJavaScript(invokeEditorScript(frame)) { sent, error ->
                if (error != null || (sent as? NSNumber)?.boolValue != true) failed()
            }
        }
    }

    override fun emitEvent(name: String, payload: JsonElement): Boolean {
        if (!validPage() || !enableTestPanel) return false
        view.evaluateJavaScript(editorEventScript(name) ?: return false, null)
        return true
    }

    override fun loadUrl(url: String, listener: NavigationListener) {
        check(url == expected && !accepted && session != null)
        this.listener = listener
        view.navigationDelegate = delegate
        checkNotNull(view.loadRequest(NSURLRequest.requestWithURL(target)))
    }

    override fun stopLoading() {
        committed = false
        listener = null
        view.navigationDelegate = null
        view.stopLoading()
    }

    override fun setActive(active: Boolean) { view.userInteractionEnabled = active }
    override fun setOnInvalidatedListener(listener: (() -> Unit)?) { invalidated = listener }

    override fun destroy() {
        invalidated = null
        stopLoading()
        unbind()
        view.removeFromSuperview()
    }

    private val delegate = object : NSObject(), WKNavigationDelegateProtocol, WKScriptMessageHandlerProtocol {
        override fun userContentController(
            userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage,
        ) {
            val message = didReceiveScriptMessage
            val origin = message.frameInfo.securityOrigin
            // WK 回调可能返回同一原生对象的新 Kotlin 包装，按实际对象地址核对来源。
            val rejection = when {
                userContentController.objcPtr() != scripts.objcPtr() || message.webView?.objcPtr() != view.objcPtr() -> "view"
                message.name != CHANNEL || !message.frameInfo.isMainFrame() -> "channel_or_frame"
                origin.protocol != "https" || origin.host != HOST || (origin.port != 0L && origin.port != 443L) -> "origin"
                !validPage() -> "document"
                else -> null
            }
            if (rejection != null) return logger.warn("dsbridge_source_rejected", "reason=$rejection")
            val current = session ?: return
            current.receive(message.body as? String) { response ->
                if (session === current && validPage()) {
                    val data = JsonPrimitive(response).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                    view.evaluateJavaScript("window.$CHANNEL.onmessage({data:$data})", null)
                }
            }
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction,
            decisionHandler: (WKNavigationActionPolicy) -> Unit,
        ) {
            val action = decidePolicyForNavigationAction
            val allow = !accepted && action.targetFrame?.isMainFrame() == true && action.request.URL?.absoluteString == expected
            if (allow) accepted = true
            decisionHandler(if (allow) WKNavigationActionPolicy.WKNavigationActionPolicyAllow
                else WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView, decidePolicyForNavigationResponse: WKNavigationResponse,
            decisionHandler: (WKNavigationResponsePolicy) -> Unit,
        ) {
            val response = decidePolicyForNavigationResponse.response as? NSHTTPURLResponse
            val allowed = decidePolicyForNavigationResponse.isForMainFrame() &&
                response?.URL?.absoluteString == expected && response.statusCode in 200L..299L
            decisionHandler(if (allowed) WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow
                else WKNavigationResponsePolicy.WKNavigationResponsePolicyCancel)
            if (!allowed && decidePolicyForNavigationResponse.isForMainFrame()) fail("HTTP ${response?.statusCode}")
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didStartProvisionalNavigation: WKNavigation?) {
            listener?.onPageStarted(expected)
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didCommitNavigation: WKNavigation?) {
            if (webView.URL?.absoluteString != expected) return fail("编辑器来源不匹配")
            committed = true
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
            if (validPage()) listener?.onPageFinished(expected) else fail("编辑器文档发生变化")
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) =
            fail("WKWebView ${withError.code}")

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) =
            fail("WKWebView ${withError.code}")

        override fun webViewWebContentProcessDidTerminate(webView: WKWebView) { invalidated?.invoke() }
    }

    private fun fail(reason: String) {
        logger.warn("ios_kn_navigation_failed", "reason=$reason")
        committed = false
        listener?.onPageFailed(expected, IllegalStateException(reason))
    }
}
