# ToolBridge 功能与 JS API 清单

## 文档结论

`toolbridge` 是 JdcrFeature 中独立的 KMP/CMP library。它把 toolsdk 的 JS 方法名、调用方向、路由入口和生命周期统一收口到 `ToolJsApiCatalog`、`ToolBridgeHandlerRegistry` 与 `ToolBridge`。

当前共 19 个命名空间，168 个去重方法名，117 个入站、52 个出站。双向共有一个同名方法。查[实现状态](JSAPI实现状态.md)了解平台能力，查[旧版索引](JSAPI旧版索引.md)了解代码位置。当前 Demo 实际开放的方法见[KN 可调用范围](#kn-可调用范围)。只有页面白名单允许、当前会话已注册的方法才有对应的原生实现。通用路由对已登记但未注入实现的方法返回 `TOOL_BRIDGE_UNSUPPORTED`。

清单来自以下代码事实

- `tools-sdk-android/toolssdk/src/main/java/com/codemao/toolssdk/view/ToolsWebView.kt`
- `tools-sdk-android/toolssdk/src/main/java/com/codemao/toolssdk/cpp/jsobjects/CppJavaScriptObjectManagerBase.kt`
- 旧库中带有 `@JavascriptInterface` 的 JS API 类
- `CppApplicationJsApi`、`OnMessageJsApi`、`CppOnMessageCallWeb` 和相关 native call site
- 预加载场景中的 `PreloadDeviceJsApi`

清单保留方法名和调用方向。参数与返回值在桥接层使用 `JsonElement` 原样传递，业务 handler 负责按旧协议解析和组装结果。

## KN 可调用范围

`EditorEventsFeature` 处理 `syncInternal.on`、`syncInternal.getCreateStartTime`、`events.on`、`events.onAsync`、`application.aiCameraAvailable`。原生通过 `application.onMessage` 查询 `last_work_change_time`，交付 `completeText` 输入及 `peripheral` 事件。

`EditorPageFeature` 提供页面可见性、设备摘要、两个顶部安全区入口、短提示和宿主指定的教学模式。课程信息仅在宿主提供数据时注册。两端启用[文件能力](文件能力.md)的两个同步目录和七个异步操作，Android 另提供网络状态快照。Demo 为剩余入站方法提供明确错误及短提示，普通配置默认关闭占位。

`EditorDevices` 组合了[输入与列表](输入与列表.md)的 4 个入口、[系统能力](系统能力.md)的 6 个入口及下列 15 个音频、相机与蓝牙方法。均为异步调用，按各自契约解析网页收到的回调。

| 业务 | 方法 | 当前范围 |
| --- | --- | --- |
| 录音 | `recorder.canRecord`、`recorder.getPermission`、`recorder.getPermissionWithoutRejectDialog`、`recorder.startRecord`、`recorder.startRecordAutoCheckPermission`、`recorder.stopRecord` | `canRecord` 仅报告会话占用。时长以毫秒计，最长 5 秒，完成后返回内存录音句柄和时长 |
| 回放 | `audio.play`、`audio.stop`、`audio.stopAll` | 用 `id` 和本轮最新录音的 `url` 回放，`body.status` 为 1 表示完成，为 2 表示未完成。拒绝任意文件和远程音频 |
| 相机 | `device.getCameraStatusAsync`、`device.getCameraPermission`、`files.addCameraImage` | 状态仅表示会话占用。拍照类型为 `actor` 或 `scene`，手动按快门后，`body.url` 返回 JPEG data URI |
| 蓝牙 | `bluetooth.getPermissionState`、`bluetooth.discover`、`bluetooth.stopDiscover` | 支持扫描和停止，按 `services` 与 `localNames` 筛选。iOS 必须提供一个服务 UUID。开始回包成功后，实际发现结果另行通知 |

设备自测面板由 Demo 显式启用。编辑器自身调用和面板共用方法白名单、原生确认和权限流程。宿主取消确认返回 `10000`。照片只回传给当前网页，原生没有上传步骤，网页收到照片后的处理取决于页面本身。测试范围见[维护与验证](维护与验证.md)。

## 功能域

| 功能域 | 主要能力 | 新实现边界 |
| --- | --- | --- |
| 页面与会话 | 创建、加载、挂载、换宿主、换页、销毁、JS 调用、事件派发 | `JdcrHybrid` 和 `ToolBridge` |
| 作品与编辑器 | 加载和保存作品、配置、素材、侧栏、导出、正则、在线判题、当前工程文件 | `application` handler 与 native-to-JS call |
| 文件与媒体 | 图片选择、拍照图片、文件读写、目录操作、缓存路径、图片下载 | `files` handler |
| 录音与音频 | 普通录音、权限、音量检测、音频播放、流式音频 | `recorder`、`audio`、`audioStream` handler |
| 设备与系统 | 设备信息、剪贴板、方向、陀螺仪、网络、相机状态、安全区 | `device`、`events` handler |
| 外设 | 蓝牙发现、连接、读写、通知、RSSI、权限 | `bluetooth` handler |
| 界面与账户 | 输入框、列表编辑、浏览器、Toast、登录、绑定手机号、用户信息 | `dialog`、`account` handler |
| 网络与实时能力 | JSON 请求、文件上传、AI Kids socket、宠物聊天和语音 | `network`、`socketIO`、`bcmpet` handler |
| 相机与播放 | 普通相机、手势相机、视频播放 | `camera`、`handcamera`、`video` handler |
| 内部同步 | 握手、创建时间、事件回调、课程模式信息 | `syncInternal`、`common` handler |
| Python 兼容 | 历史 `postMessage` 和 `asyncPostMessage` 名称 | 两项历史名称作为示例占位，旧实现已注释 |

## JS API 方向说明

- 网页到原生的方法由 `ToolBridgeHandlerRegistry` 注册到 `JsRouter`。
- 原生到网页的方法由 `ToolBridge.callJavaScript` 校验后交给 `JdcrHybrid.callJs`。
- 双向方法同时保留在清单中，并只把明确属于网页到原生的名称放入 router。
- `application.aiCameraAvailable` 和 `application.finish` 是预加载拦截路径，清单将它们作为网页到原生入口保留。
- `python` 的两个方法允许注册，Demo 仅返回未实现。唯一双向名称为 `socketIO.onMessage`。

## 完整方法清单

每项的方向、同步与异步、旧版调用点和用途见[旧版索引](JSAPI旧版索引.md)。下列名称省略命名空间前缀。

### application

`aiCameraAvailable`、`finish`、`setUserData`、`loadWork`、`saveWork`、`setConfigurations`、`setMaterialConfigs`、`exportWork`、`addMaterials`、`executeRegExp`、`shareWork`、`playWork`、`stopWork`、`setWork`、`getSidebarButtonRect`、`getSidebarImPosition`、`getConfigurations`、`checkIfCurrentWoodProjectEmpty`、`checkIfCurrentWoodProjectChanged`、`getCurrentUploadedWoodProject`、`setCurrentProjectOpenFile`、`setOjCode`、`getOjCode`、`onlineJudge`、`resetEditorStatus`、`removeConfigurations`、`onMessage`、`onPlayerMessage`、`getAiTutorParam`、`getAiMatchTimeLimit`、`setAiTutorStatus`、`checkInited`、`resetSidebarTaskStatus`、`getSidebarButtonStatus`、`setSidebarTaskContent`、`stopSidebarTaskMedia`、`getWorkStatus`、`resetWorkStatus`、`getDeviceInUse`、`getWorkSnapshot`

### files

`addAiImage`、`addImages`、`selectImage`、`read`、`write`、`fileExists`、`readFilesOfDirectory`、`deleteFilesAtPath`、`copyMediaPipeFiles`、`downloadImageBase64`、`captureImage`、`addCameraImage`、`writeToCurrentToolPath`、`readFromCurrentToolPath`、`getStorageDir`、`getBundleDir`

### recorder

`startRecordAutoCheckPermission`、`startRecord`、`stopRecord`、`getPermission`、`getPermissionWithoutRejectDialog`、`enableVoiceDetection`、`disableVoiceDetection`、`checkPermission`、`goAppPermissionSettings`、`canRecord`、`startRecordStream`、`stopRecordStream`

### bluetooth

`discover`、`isConnect`、`connect`、`disconnect`、`write`、`read`、`enableNotifications`、`readRssi`、`stopDiscover`、`getPermissionState`、`gotoSystemSettings`

### events

`onAsync`、`setReturnButtonVisible`、`getSafeAreaTopBarHeight`、`on`

### syncInternal

`getCreateStartTime`、`on`、`dispatchHandshake`

### device

`getSafeAreaTopBarHeight`、`setInterfaceOrientation`、`enableTiltDetection`、`disableTiltDetection`、`getCameraPermission`、`getDeviceInfo`、`readText`、`writeText`、`isWebViewRenderGone`、`getWebviewStatus`、`getCameraStatusAsync`、`getNetworkState`、`getCameraStatus`

### audio

`play`、`stop`、`stopAll`、`editAudio`、`playStream`、`stopStream`

### dialog

`openInputDialog`、`openInputDialogWithConfig`、`openInputDialogWithConfigArray`、`openWebBrowserWithConfig`、`openListEditorDialog`、`showToast`

### account

`bindPhone`、`login`、`getUserData`

### network

`jsonFetch`、`fileUpload`

### video

`play`

### socketIO

`connect`、`disconnect`、`beginSystemAsk`、`onMessage`

### camera

`start`、`switchOrientation`、`capture`、`close`、`setRotation`、`closeDialog`

### handcamera

`setConfig`、`openCamera`、`updateCamera`、`switchOrientation`、`setRotation`、`closeCamera`、`enableNotify`、`onGesture`、`onGestureV2`、`onPosition`、`onPositionV2`

### bcmpet

`setEmotionConfig`、`loadAssets`、`show`、`hide`、`chatStart`、`chatPlayAudio`、`chatEnd`、`setKeywordConfig`、`hearStart`、`hearStop`、`exit`、`chatEvent`、`chatEventV2`、`onHearKeyword`、`onHearKeywordTimeout`

### audioStream

`openSocket`、`sendMessage`、`closeSocket`、`playAudio`、`playAudioCache`、`stopAudio`、`stopTask`、`stopAllTasks`、`onChatMessage`、`onPlayerMessage`

### common

`getCourseInfo`、`getNewWorkMode`、`getToolsPageVisible`

### python

`asyncPostMessage`、`postMessage`

## application 消息事件

`application.onMessage` 的 method 名称保持为 `onMessage`。第二层消息类型沿用旧协议，当前代码中能确认的类型包括 `nativeEvent`、`appLifecycle`、`workLifecycle`、`softKeyboardChanged`、`webviewSizeChanged`、`showSdkVersionLogDialog`、`startGuide`、`closeGuide`、`getGuidanceFinished`、`getCurrentGuidanceStep`、`playGuideBgm`、`stopGuideBgm`、`showBackPackPage`、`hideBackPackPage`、`openHistoryBackupDialog`、`startScreenshot`、`endScreenshot`、`aiCameraAvailable`、`checkWorkSaveEnable`、`setNewWorkModeTagText`、`setNewWorkModeImVisible`、`getNewWorkModeImWidth`、`getNewWorkModeImPosition`、`getNekoRuntimeStatus`、`setNewWorkMode`、`quitFullScreen`、`openAlbumSucceed`、`checkBlockType`、`getBlockCount`、`getTargetIframe`、`getBcmChangeState`、`last_work_change_time`、`runnerStage`。

`application.onPlayerMessage` 的消息类型包括 `setPlayerUI`、`startWork`、`resetPlayer`、`enableVirtualKeyBoardBtn`。

## 从零重构后的分层

| 层 | 代码位置 | 所有权 |
| --- | --- | --- |
| 协议目录 | `toolbridge/src/commonMain/.../api` | 维护全量名字、方向和路由白名单 |
| 统一回包 | `toolbridge/src/commonMain/.../bridge` | 约束成功、参数错误和未接入能力 |
| handler 注册 | `ToolBridgeHandlerRegistry` | 由平台或业务注入具体能力，不持有 Context |
| 会话编排 | `toolbridge/src/commonMain/.../session` | 管理加载、JS 调用、事件派发和销毁 |
| CMP 入口 | `toolbridge/src/commonMain/.../compose` | 组合持有 `ToolBridge`，复用 `HybridView` |
| 平台工厂 | `androidMain`、`iosMain` | 只组装 `JdcrHybrid` 后端和平台路由 |

WebView、线程、页面切换、宿主租约和销毁语义全部复用 `JdcrWebView/jdcrhybrid`。平台业务只需要实现 handler，并决定需要的本地库。当前没有在 commonMain 引入 Android Context、Activity、WebView、权限对象或文件对象。

## 当前实现状态

[逐方法对照表](JSAPI实现状态.md)区分完整实现、部分实现和未实现。Android 本地能力包仅向线上 KN 提供网络快照。线上 `files.fileExists` 只检查本轮虚拟目录。作品保存与上传、账户登录、蓝牙连接及读写等尚未完成。平台能力的实际验收见[维护与验证](维护与验证.md)。
