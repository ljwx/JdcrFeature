package com.jdcr.toolbridge.bridge

import com.jdcr.hybrid.exception.JsErrorCode
import com.jdcr.toolbridge.api.ToolJsApiCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun invokeEditorScript(frame: String): String =
    "(function(){if(!window._handleMessageFromNative)return false;" +
        "window._handleMessageFromNative($frame);return true;})()"

internal fun editorEventScript(name: String): String? = when (name) {
    "jdcr.devices", "jdcr.peripheral" -> "window.dispatchEvent(new Event('$name'))"
    else -> null
}

private fun Set<String>.asJson() = JsonArray(map(::JsonPrimitive))

/** 只有同步通知可立即确认收件。同步读取必须使用本轮快照或明确失败。 */
internal fun editorScript(
    channel: String,
    api: EditorMethods,
    testPanel: Boolean,
    panelBottom: Int = 0,
): String = """
    (() => {
        if (window !== window.top) return;
        const port = window.$channel;
        const async = ${api.asynchronous.asJson()};
        const methods = ${api.names.asJson()};
        const placeholders = ${api.placeholders.asJson()};
        const outbound = ${if (testPanel) ToolJsApiCatalog.outboundMethods.asJson() else "[]"};
        const snapshots = ${JsonObject(api.syncValues)};
        const panelBottom = $panelBottom;
        const probes = new Set();
        const failure = (code, message) => ({status:5000, code, body:{message}});
        const report = (error, line, column) => {
            const match = /:(\d+):(\d+)/.exec(error?.stack || "");
            const data = {type:error?.name, line:line || Number(match?.[1]), column:column || Number(match?.[2])};
            port.postMessage(JSON.stringify({method:"_jdcr.scriptError", data}));
        };
        window.addEventListener("error", e => report(e.error, e.lineno, e.colno));
        window.addEventListener("unhandledrejection", e => report(e.reason));
        const finish = (name, body, complete = true) => {
            if (!/^dscb[0-9]{1,10}$/.test(name) || typeof window[name] !== "function") return;
            const cb = window[name];
            if (complete) delete window[name];
            cb(body);
        };
        port.onmessage = event => {
            const msg = JSON.parse(event.data);
            finish(msg.callback, msg.result, msg.complete !== false);
        };
        window._dsbridge = { call(method, raw) {
            const {data, _dscbstub:callback} = JSON.parse(raw);
            if (method === "_dsb.hasNativeMethod") {
                const type = async.includes(data.name) ? "asyn" : "syn";
                const available = methods.includes(data.name) &&
                    (!data.type || data.type === "all" || data.type === type);
                if (!available && probes.size < 128 && !probes.has(data.name)) {
                    probes.add(data.name);
                    port.postMessage(JSON.stringify({method:"_jdcr.missing",data:data.name}));
                }
                return JSON.stringify({data:available});
            }
            const internal = method === "_dsb.returnValue" || method === "_dsb.dsinit";
            const supported = methods.includes(method) || internal;
            const placeholder = placeholders.includes(method);
            // 占位调用不需要业务数据。未知调用仅留下方法名，避免发送敏感 payload。
            const msg = JSON.stringify(supported ? {method, data:placeholder ? null : data, callback} : {method});
            const oversize = msg.length > $EDITOR_FRAME_LIMIT;
            if (oversize) {
                const id = method === "_dsb.returnValue" && Number.isSafeInteger(data?.id) ? data.id : null;
                port.postMessage(JSON.stringify({method:"_jdcr.oversize",data:id}));
            } else {
                port.postMessage(msg);
            }
            if (oversize || !supported) {
                const error = oversize ? failure("${JsErrorCode.MESSAGE_TOO_LARGE}", "消息过大") :
                    failure("${JsErrorCode.METHOD_DENIED}", "方法未开放");
                if (callback) Promise.resolve().then(() => finish(callback, JSON.stringify(error)));
                return JSON.stringify({code:-1,data:error});
            }
            if (callback) return "{}";
            if (placeholder) return JSON.stringify({code:0,data:failure("${ToolBridgeErrorCode.UNSUPPORTED}", method + " 暂未接入")});
            if (async.includes(method)) return JSON.stringify({code:-1,data:failure("${ToolBridgeErrorCode.INVALID_PAYLOAD}", "需要异步回调")});
            if (Object.prototype.hasOwnProperty.call(snapshots,method)) {
                return JSON.stringify({code:0,data:JSON.stringify(snapshots[method])});
            }
            return '{"code":0,"data":{"status":2000}}';
        }};
        ${if (testPanel) DEVICE_PANEL else ""}
    })();
""".trimIndent()
