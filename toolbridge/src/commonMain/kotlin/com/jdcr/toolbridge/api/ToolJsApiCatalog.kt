package com.jdcr.toolbridge.api

/** 旧 toolsdk 对网页公开的命名空间方向。 */
enum class ToolJsApiDirection {
    /** 网页调用原生。 */
    JAVA_SCRIPT_TO_NATIVE,

    /** 原生通过 bridge.callJs 调用网页。 */
    NATIVE_TO_JAVA_SCRIPT,

    /** 命名空间双向使用，单个方法的方向由 ToolJsApiCatalog 定义。 */
    BOTH,
}

data class ToolJsApiModule(
    val namespace: String,
    val methods: Set<String>,
    val direction: ToolJsApiDirection,
    /** 只包含网页到原生的方法。原生主动调用的方法仍保留在 methods 清单。 */
    val routerMethods: Set<String> = if (direction == ToolJsApiDirection.NATIVE_TO_JAVA_SCRIPT) emptySet() else methods,
) {
    init {
        require(namespace.isNotBlank()) { "JS 命名空间不能为空" }
        require(namespace.none { it == '.' }) { "JS 命名空间不能包含点号" }
        require(methods.isNotEmpty()) { "JS 方法清单不能为空: $namespace" }
        require(methods.all { it.isNotBlank() && '.' !in it }) {
            "JS 方法名必须是不带命名空间的非空名称: $namespace"
        }
    }
}

/**
 * 兼容清单是重构的边界。新增平台实现前先在这里登记方法，避免业务代码自行散落字符串。
 * 同一命名空间下可能同时存在入站、出站和双向方法，调用前应校验完整方法名。
 */
object ToolJsApiCatalog {
    // 默认是异步入站。同步入站和出站单列，双向方法在两个方向各声明一次。
    private class Contract(
        val namespace: String,
        vararg asyncInbound: String,
        val syncInbound: Set<String> = emptySet(),
        val outbound: Set<String> = emptySet(),
    ) {
        private val inbound = asyncInbound.toSet() + syncInbound
        val module = ToolJsApiModule(
            namespace = namespace,
            methods = inbound + outbound,
            direction = when {
                inbound.isEmpty() -> ToolJsApiDirection.NATIVE_TO_JAVA_SCRIPT
                outbound.isEmpty() -> ToolJsApiDirection.JAVA_SCRIPT_TO_NATIVE
                else -> ToolJsApiDirection.BOTH
            },
            routerMethods = inbound,
        )
    }

    private val contracts = listOf(
        Contract(
            "application",
            syncInbound = setOf("aiCameraAvailable", "finish"),
            outbound = setOf(
                "setUserData", "loadWork", "saveWork", "setConfigurations", "setMaterialConfigs",
                "exportWork", "addMaterials", "executeRegExp", "shareWork", "playWork", "stopWork",
                "setWork", "getSidebarButtonRect", "getSidebarImPosition", "getConfigurations",
                "checkIfCurrentWoodProjectEmpty", "checkIfCurrentWoodProjectChanged",
                "getCurrentUploadedWoodProject", "setCurrentProjectOpenFile", "setOjCode", "getOjCode",
                "onlineJudge", "resetEditorStatus", "removeConfigurations", "onMessage", "onPlayerMessage",
                "getAiTutorParam", "getAiMatchTimeLimit", "setAiTutorStatus", "checkInited",
                "resetSidebarTaskStatus", "getSidebarButtonStatus", "setSidebarTaskContent",
                "stopSidebarTaskMedia", "getWorkStatus", "resetWorkStatus", "getDeviceInUse", "getWorkSnapshot",
            ),
        ),
        Contract(
            "files",
            "addAiImage", "addImages", "selectImage", "read", "write", "fileExists",
            "readFilesOfDirectory", "deleteFilesAtPath", "copyMediaPipeFiles",
            "downloadImageBase64", "captureImage", "addCameraImage", "writeToCurrentToolPath",
            "readFromCurrentToolPath",
            syncInbound = setOf("getStorageDir", "getBundleDir"),
        ),
        Contract(
            "recorder",
            "startRecordAutoCheckPermission", "startRecord", "stopRecord", "getPermission",
            "getPermissionWithoutRejectDialog", "enableVoiceDetection", "disableVoiceDetection",
            "checkPermission", "goAppPermissionSettings", "canRecord", "startRecordStream", "stopRecordStream",
        ),
        Contract(
            "bluetooth",
            "discover", "isConnect", "connect", "disconnect", "write", "read", "enableNotifications",
            "readRssi", "stopDiscover", "getPermissionState", "gotoSystemSettings",
        ),
        Contract(
            "events",
            "onAsync", "setReturnButtonVisible", "getSafeAreaTopBarHeight",
            syncInbound = setOf("on"),
        ),
        Contract(
            "syncInternal",
            "getCreateStartTime",
            syncInbound = setOf("on"),
            outbound = setOf("dispatchHandshake"),
        ),
        Contract(
            "device",
            "getSafeAreaTopBarHeight", "setInterfaceOrientation", "enableTiltDetection",
            "disableTiltDetection", "getCameraPermission", "getDeviceInfo", "readText", "writeText",
            "isWebViewRenderGone", "getWebviewStatus", "getCameraStatusAsync",
            syncInbound = setOf("getNetworkState", "getCameraStatus"),
        ),
        Contract(
            "audio",
            "play", "stop", "stopAll", "editAudio", "playStream", "stopStream",
        ),
        Contract(
            "dialog",
            "openInputDialog", "openInputDialogWithConfig", "openInputDialogWithConfigArray",
            "openWebBrowserWithConfig", "openListEditorDialog", "showToast",
        ),
        Contract(
            "account",
            "bindPhone", "login", "getUserData",
        ),
        Contract(
            "network",
            "jsonFetch", "fileUpload",
        ),
        Contract(
            "video",
            "play",
        ),
        Contract(
            "socketIO",
            "connect", "disconnect", "beginSystemAsk", "onMessage",
            outbound = setOf("onMessage"),
        ),
        Contract(
            "camera",
            "start", "switchOrientation", "capture", "close", "setRotation",
            outbound = setOf("closeDialog"),
        ),
        Contract(
            "handcamera",
            "setConfig", "openCamera", "updateCamera", "switchOrientation", "setRotation",
            "closeCamera", "enableNotify",
            outbound = setOf("onGesture", "onGestureV2", "onPosition", "onPositionV2"),
        ),
        Contract(
            "bcmpet",
            "setEmotionConfig", "loadAssets", "show", "hide", "chatStart", "chatPlayAudio",
            "chatEnd", "setKeywordConfig", "hearStart", "hearStop",
            outbound = setOf("exit", "chatEvent", "chatEventV2", "onHearKeyword", "onHearKeywordTimeout"),
        ),
        Contract(
            "audioStream",
            "openSocket", "sendMessage", "closeSocket", "playAudio", "playAudioCache", "stopAudio",
            "stopTask", "stopAllTasks",
            outbound = setOf("onChatMessage", "onPlayerMessage"),
        ),
        Contract(
            "common",
            "getCourseInfo", "getNewWorkMode", "getToolsPageVisible",
        ),
        // 旧 PythonJsApi 已注释。保留历史同步和异步路由，由未实现处理器明确回复。
        Contract(
            "python",
            "asyncPostMessage",
            syncInbound = setOf("postMessage"),
        ),
    )

    val modules: List<ToolJsApiModule> = contracts.map { it.module }
    val routerModules: List<ToolJsApiModule> = modules.filter { it.routerMethods.isNotEmpty() }
    val allMethods: Set<String> = qualifiedNames { it.module.methods }
    val inboundMethods: Set<String> = qualifiedNames { it.module.routerMethods }

    /** 旧 DSBridge 无回调参数的入站方法。其余入站方法通过回调异步返回。 */
    val syncInboundMethods: Set<String> = qualifiedNames { it.syncInbound }
    val outboundMethods: Set<String> = qualifiedNames { it.outbound }

    private fun qualifiedNames(select: (Contract) -> Set<String>): Set<String> =
        contracts.flatMapTo(linkedSetOf()) { contract ->
            select(contract).map { "${contract.namespace}.$it" }
        }

    fun contains(fullName: String): Boolean = fullName in allMethods

    fun containsInbound(fullName: String): Boolean = fullName in inboundMethods

    fun containsOutbound(fullName: String): Boolean = fullName in outboundMethods

    fun module(namespace: String): ToolJsApiModule? = modules.firstOrNull { it.namespace == namespace }
}
