package com.jdcr.toolbridge.feature.files

import kotlinx.coroutines.flow.MutableStateFlow

/** 目录由文件路径推导。关闭时丢弃整张表，并阻止并发写入重新创建已关闭的会话。 */
internal class SessionFiles {
    private class Entry(val text: String, val bytes: Int)

    private val entries = MutableStateFlow<Map<String, Entry>?>(emptyMap())

    val closed: Boolean get() = entries.value == null

    fun close() {
        entries.value = null
    }

    fun read(path: String): String? = entries.value?.get(path)?.text

    fun exists(path: String): Boolean {
        val current = entries.value ?: return false
        return path == STORAGE_DIR || path in current || current.keys.any { it.startsWith("$path/") }
    }

    fun list(directory: String): List<String>? {
        val current = entries.value ?: return null
        val prefix = "$directory/"
        val names = current.keys.filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
            .sorted()
        return names.takeIf { directory == STORAGE_DIR || it.isNotEmpty() }
    }

    fun write(path: String, text: String): Boolean {
        if (text.length > MAX_FILE_BYTES) return false
        val size = text.encodeToByteArray().size
        if (size > MAX_FILE_BYTES) return false
        val entry = Entry(text, size)
        while (true) {
            val current = entries.value ?: return false
            val previous = current[path]
            if (previous == null) {
                if (current.size >= MAX_FILES) return false
                // 文件不能与目录同名，也不能成为其他文件的父目录。
                if (current.keys.any { it.startsWith("$path/") || path.startsWith("$it/") }) return false
            }
            val bytes = current.values.sumOf { it.bytes } - (previous?.bytes ?: 0) + size
            if (bytes > MAX_TOTAL_BYTES) return false
            if (entries.compareAndSet(current, current + (path to entry))) return true
        }
    }

    fun delete(paths: Set<String>): Boolean {
        val directories = paths.map { "$it/" }
        while (true) {
            val current = entries.value ?: return false
            val kept = current.filterKeys { path ->
                path !in paths && directories.none { path.startsWith(it) }
            }
            if (entries.compareAndSet(current, kept)) return true
        }
    }

    companion object {
        const val STORAGE_DIR = "codemaotools://kn-session"
        const val MAX_FILES = 128
        const val MAX_TOTAL_BYTES = 1024 * 1024

        // 内容依次进入结果 JSON、DSBridge 帧、iOS 脚本字符串。每字节最坏展开 9 倍。
        const val MAX_FILE_BYTES = 24 * 1024
        private const val MAX_PATH_LENGTH = 240

        fun storagePath(url: String?, allowDirectory: Boolean = false): String? {
            if (url == null || url.length > STORAGE_DIR.length + MAX_PATH_LENGTH + 2) return null
            val path = if (allowDirectory) url.removeSuffix("/") else url
            if (allowDirectory && path == STORAGE_DIR) return path
            if (!path.startsWith("$STORAGE_DIR/")) return null
            return path.takeIf { validRelativePath(path.removePrefix("$STORAGE_DIR/")) }
        }

        fun toolPath(name: String?): String? =
            if (name != null && validRelativePath(name)) "tool/$name" else null

        // 不解码 URL，不拼接宿主目录。两类键的前缀互不重叠。
        private fun validRelativePath(name: String): Boolean =
            name.length in 1..MAX_PATH_LENGTH &&
                name.none { it.isISOControl() || it in "\\:%?#" } &&
                name.split('/').none { it.isBlank() || it == "." || it == ".." }
    }
}
