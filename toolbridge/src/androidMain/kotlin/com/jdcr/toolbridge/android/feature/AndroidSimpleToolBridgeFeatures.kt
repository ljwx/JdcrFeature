package com.jdcr.toolbridge.android.feature

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.jdcr.toolbridge.bridge.ToolBridgeHandlerRegistry
import com.jdcr.toolbridge.bridge.ToolBridgeReply
import com.jdcr.toolbridge.feature.ToolBridgeFeature
import com.jdcr.toolbridge.logging.ToolBridgeLogger
import com.jdcr.toolbridge.logging.debug
import com.jdcr.toolbridge.logging.error
import com.jdcr.toolbridge.logging.info
import com.jdcr.toolbridge.logging.warn
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Android 设备域的低风险能力。Context 只存在于 androidMain。 */
class AndroidDeviceToolBridgeFeature(
    context: Context,
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
) : ToolBridgeFeature {
    private val appContext = context.applicationContext

    override val id: String = "device"

    override fun install(registry: ToolBridgeHandlerRegistry.Builder): Unit {
        registry.register("device", "getNetworkState") {
            logger.debug("android_device_get_network_state_start")
            ToolBridgeReply.success(networkResult(appContext, logger))
                .also { logger.debug("android_device_get_network_state_success") }
        }
    }
}

/** Android 文件域的目录和存在性能力。返回值保留旧 toolsdk 的 IResult 形状。 */
class AndroidFilesToolBridgeFeature(
    context: Context,
    private val logger: ToolBridgeLogger = defaultToolBridgeLogger,
) : ToolBridgeFeature {
    private val appContext = context.applicationContext

    override val id: String = "files"

    override fun install(registry: ToolBridgeHandlerRegistry.Builder): Unit {
        registry.register("files", "fileExists") { payload ->
            val path = payload.objectString("url")
            val exists = path?.let(::toLocalFile)?.exists() == true
            logger.debug("android_files_file_exists", "path=${safePathLabel(path)} exists=$exists")
            ToolBridgeReply.success(
                toolResult(
                    status = if (exists) STATUS_SUCCESS else STATUS_FILE_NOT_EXISTS,
                ),
            )
        }
        registry.register("files", "getStorageDir") {
            logger.debug("android_files_get_storage_dir_start")
            storageDirectory(appContext, logger)?.let { ToolBridgeReply.success(it) }
                ?: ToolBridgeReply.failed("无法创建 toolsdk 缓存目录")
        }
        registry.register("files", "getBundleDir") {
            logger.debug("android_files_get_bundle_dir_success")
            ToolBridgeReply.success(bundleDirectory())
        }
    }
}

/** 仅对 KN 暴露同步读快照。不要给线上页面开放任意本机路径的 fileExists。 */
fun androidKnSyncValues(
    context: Context,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): Map<String, JsonElement> = buildMap {
    val app = context.applicationContext
    put("device.getNetworkState", networkResult(app, logger))
}

private fun networkResult(context: Context, logger: ToolBridgeLogger) =
    toolResult(body = buildJsonObject { put("state", currentNetworkState(context, logger)) })

private fun bundleDirectory() = toolResult(body = buildJsonObject { put("dir", SCHEME_URL) })

private fun storageDirectory(context: Context, logger: ToolBridgeLogger): JsonElement? {
    val directory = File(context.cacheDir, CACHE_DIRECTORY)
    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
        logger.error("android_files_get_storage_dir_failed", "reason=mkdirs")
        return null
    }
    logger.info("android_files_get_storage_dir_success")
    return toolResult(body = buildJsonObject { put("dir", "$SCHEME_URL${directory.absolutePath}") })
}

/** 默认的四个快速可用能力，可直接传给 [ToolBridgeConfiguration.features]。 */
fun androidSimpleToolBridgeFeatures(
    context: Context,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): List<ToolBridgeFeature> = listOf(
    AndroidDeviceToolBridgeFeature(context, logger),
    AndroidFilesToolBridgeFeature(context, logger),
)

internal const val STATUS_SUCCESS = 2000
internal const val STATUS_FILE_NOT_EXISTS = 7143
internal const val SCHEME_URL = "codemaotools://"
internal const val CACHE_DIRECTORY = "tools_sdk/project_file_cache"

internal fun toolResult(status: Int = STATUS_SUCCESS, body: JsonElement = JsonNull): JsonElement =
    buildJsonObject {
        put("status", status)
        put("body", body)
    }

internal fun JsonElement.objectString(key: String): String? =
    (this as? JsonObject)?.get(key)
        ?.let { it as? JsonPrimitive }
        ?.contentOrNull
        ?.takeIf { it.isNotBlank() }

/** 接受旧 toolsdk 返回的 codemaotools:// 路径，也接受标准 file:// 路径。 */
internal fun toLocalFile(rawPath: String): File? {
    val value = rawPath.trim()
    if (value.isEmpty()) return null
    val path = when {
        value.startsWith(SCHEME_URL) -> value.removePrefix(SCHEME_URL)
        value.startsWith("file://") -> Uri.parse(value).path
        else -> value
    }
    return path?.takeIf { it.isNotEmpty() }?.let(::File)
}

/** 本期迁移约定，1 Wi-Fi、2 蜂窝、3 无网络，其他传输类型使用 5、6、7。 */
@Suppress("DEPRECATION")
internal fun currentNetworkState(
    context: Context,
    logger: ToolBridgeLogger = defaultToolBridgeLogger,
): Int {
    return try {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return 3
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
            when {
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> 1
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> 2
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> 5
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true -> 6
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> 7
                else -> 3
            }
        } else {
            @Suppress("DEPRECATION")
            val info = manager.activeNetworkInfo
            if (info?.isConnected != true) {
                3
            } else {
                @Suppress("DEPRECATION")
                when (info.type) {
                    ConnectivityManager.TYPE_WIFI -> 1
                    ConnectivityManager.TYPE_MOBILE -> 2
                    else -> 5
                }
            }
        }
    } catch (error: Exception) {
        logger.warn("android_device_network_state_failed", error = error)
        3
    }
}

private fun safePathLabel(path: String?): String = when {
    path.isNullOrBlank() -> "missing"
    path.startsWith(SCHEME_URL) -> "codemaotools://${path.substringAfterLast('/')}"
    path.startsWith("file://") -> "file://${path.substringAfterLast('/')}"
    else -> path.substringAfterLast('/')
}
