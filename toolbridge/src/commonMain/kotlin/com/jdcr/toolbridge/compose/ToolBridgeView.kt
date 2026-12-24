package com.jdcr.toolbridge.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.jdcr.hybrid.compose.HybridView
import com.jdcr.hybrid.document.PageRequest
import com.jdcr.toolbridge.factory.ToolBridgeFactory
import com.jdcr.toolbridge.session.ToolBridge
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** CMP 页面入口。实例由当前组合持有，离开组合时销毁，租约由 HybridView 管理。 */
@Composable
fun ToolBridgeView(
    factory: ToolBridgeFactory,
    request: PageRequest,
    modifier: Modifier = Modifier,
    onReady: () -> Unit = {},
    onError: (Throwable) -> Unit = {},
): Unit {
    ToolBridgeSessionView(factory, request, modifier, { onReady() }, onError)
}

/** 自测或业务按钮通过当前就绪会话调用 JS。组合离开或文档结束后这个会话不可复用。 */
@Composable
fun ToolBridgeSessionView(
    factory: ToolBridgeFactory,
    request: PageRequest,
    modifier: Modifier = Modifier,
    onReady: (ToolBridge) -> Unit,
    onError: (Throwable) -> Unit = {},
): Unit {
    val latestReady by rememberUpdatedState(onReady)
    val latestError by rememberUpdatedState(onError)
    val result = rememberToolBridge(factory)
    LaunchedEffect(result, request) {
        val bridge = result.getOrElse {
            latestError(it)
            return@LaunchedEffect
        }
        val document = bridge.load(request)
        if (document.awaitReady()) {
            bridge.logReady(request)
            latestReady(bridge)
        }
        val error = document.awaitEnd()
        // 离开组合或换页会取消当前协程。仍挂载时的引擎失效需要让宿主展示重试。
        currentCoroutineContext().ensureActive()
        bridge.logDocumentError(request, error)
        latestError(error)
    }
    result.getOrNull()?.let { bridge ->
        HybridView(
            hybrid = bridge.engine,
            modifier = modifier,
            onError = latestError,
        )
    }
}

@Composable
private fun rememberToolBridge(factory: ToolBridgeFactory): Result<ToolBridge> =
    remember(factory) { ToolBridgeOwner(createToolBridge(factory)) }.result

private class ToolBridgeOwner(
    val result: Result<ToolBridge>,
) : RememberObserver {
    override fun onRemembered(): Unit = Unit

    override fun onForgotten(): Unit {
        result.getOrNull()?.destroy()
    }

    override fun onAbandoned(): Unit {
        result.getOrNull()?.destroy()
    }
}

private fun createToolBridge(factory: ToolBridgeFactory): Result<ToolBridge> = try {
    factory.createBridge().also { result ->
        val failure = result.exceptionOrNull()
        if (failure is CancellationException || failure is Error) throw failure
    }
} catch (cancel: CancellationException) {
    throw cancel
} catch (failure: Exception) {
    Result.failure(failure)
}
