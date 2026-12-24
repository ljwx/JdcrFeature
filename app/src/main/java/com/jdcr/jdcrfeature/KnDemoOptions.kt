package com.jdcr.jdcrfeature

import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder

private const val KN_HOST = "tanyue-kn.codemao.cn"
internal const val KN_ORIGIN = "https://$KN_HOST"

internal enum class KnSource { WORK_ID, FILE_URL, COURSE_URL, TEST_URL }

/** 对齐旧 Demo 的 KN 冷启动参数，完整测试地址只做校验并原样传递。 */
internal data class KnDemoOptions(
    val source: KnSource,
    val value: String,
    val landscape: Boolean,
) {
    fun validationError(): String? = when (source) {
        KnSource.WORK_ID -> if (value.all { it in '0'..'9' } && value.toLongOrNull() != null) {
            null
        } else {
            "请输入有效的作品 ID，0 表示新建"
        }
        KnSource.FILE_URL, KnSource.COURSE_URL ->
            if (parseHttpsUrl(value) != null) null else "请输入有效的 HTTPS 链接"
        KnSource.TEST_URL ->
            if (isKnEditorUrl(value)) null else "测试地址仅支持 $KN_ORIGIN/editor/"
    }

    fun editorUrl(startTime: Long, traceId: String): String {
        validationError()?.let { throw IllegalArgumentException(it) }
        val target = when (source) {
            KnSource.WORK_ID -> "workId=${value.toLong()}"
            KnSource.FILE_URL -> "fileUrl=${encodeQueryValue(value)}"
            KnSource.COURSE_URL -> "courseUrl=${encodeQueryValue(courseAutoSaveUrl(value))}"
            KnSource.TEST_URL -> return value
        }
        return buildString {
            append("$KN_ORIGIN/editor/?$target&toolType=TANYUE_KN")
            // 沿用 ToolsData 的公开演示默认值，不携带用户 token。
            append("&appId=1&signature=123456")
            if (landscape) append("&stageType=2")
            append("&playerType=1&toolMode=normal&start_time=$startTime&api_env=production")
            append("&traceId=${encodeQueryValue(traceId)}")
        }
    }
}

/** 主文档只允许固定编辑器路径，避免用户信息、端口和编码路径混淆来源。 */
internal fun isKnEditorUrl(url: String): Boolean {
    val uri = parseHttpsUrl(url) ?: return false
    return uri.rawAuthority.equals(KN_HOST, ignoreCase = true) &&
        (uri.rawPath == "/editor/" || uri.rawPath == "/editor") &&
        uri.rawFragment == null
}

private fun parseHttpsUrl(value: String): URI? {
    if (value.any { it == '\\' || it.isISOControl() || it.isWhitespace() }) return null
    val uri = try {
        URI(value)
    } catch (_: URISyntaxException) {
        return null
    }
    return uri.takeIf {
        it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrEmpty() &&
            it.rawUserInfo == null && it.rawAuthority?.endsWith(':') == false &&
            (it.port == -1 || it.port in 1..65535)
    }
}

// noUploadSave 属于内层课程地址，保留原始查询参数的编码和片段。
private fun courseAutoSaveUrl(url: String): String {
    val base = url.substringBefore('#')
    val separator = when {
        '?' !in base -> "?"
        base.endsWith('?') || base.endsWith('&') -> ""
        else -> "&"
    }
    return base + separator + "noUploadSave=1" + url.substring(base.length)
}

private fun encodeQueryValue(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")
