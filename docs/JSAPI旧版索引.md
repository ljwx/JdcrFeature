# 旧版 JS API 索引

本页可以按方法全名查找调用方向、回调形式和旧代码位置。新库各方法的可用性见[实现状态](JSAPI实现状态.md)，目录定义见 [ToolJsApiCatalog.kt](../toolbridge/src/commonMain/kotlin/com/jdcr/toolbridge/api/ToolJsApiCatalog.kt)。

## 统计口径

| 旧协议 | 数量 | 如何识别 |
| --- | ---: | --- |
| 入站，网页调用原生 | 117 | 113 个有效业务注解方法、2 个预加载拦截入口、2 个历史 Python 占位 |
| 入站同步 | 9 | JS 不传回调，旧 Android 方法直接返回或由拦截器消费 |
| 入站异步 | 108 | 通过 DSBridge 回调返回，即使原生在调用时立即回复也归入此类 |
| 出站，原生调用网页 | 52 | 异步发送。区分有结果回调和单向通知 |
| 双向 | 1 | `socketIO.onMessage` 在两个方向共享全名 |
| 去重后 | 168 | 19 个命名空间，117 + 52 − 1 |

从原有 146 个名称出发，沿原生调用点追踪拼接后的全名，补入 22 个出站方法。表中用 **补录** 标出，分别来自 `application` 10 个、`camera` 1 个、`handcamera` 4 个、`bcmpet` 5 个、`audioStream` 2 个。原有 `socketIO.onMessage` 增加出站方向，不重复计数。页面内部消息名、DSBridge 自身的管理方法以及无法静态确定的任意事件名不计入本表。

## KN 对照

**入站时**，KN 主脚本通过 `syncInternal.on` 直接上报 `CONFIG_SDK`，调用 `syncInternal.getCreateStartTime` 时传入回调。网页调用 `application.finish` 和 `application.aiCameraAvailable` 时不传回调，旧宿主在预加载时拦截。`finish` 表示预加载结束。

**出站时**，原生可调用 KN 网页 SDK 暴露的 `application.loadWork`、`application.saveWork`、`application.onMessage`、`application.checkInited` 等入口。原生调用 `application.onMessage` 时，`last_work_change_time`、`peripheral` 等是参数中的消息类型。旧版 KN 通过该通道查询 `getDeviceInUse`，直调 `application.getDeviceInUse` 仅见于 Python 分支。原生查询摄像头能力也可用 `application.onMessage` 携带 `aiCameraAvailable`。

下表覆盖旧 SDK 多种工具，包括 Wood、Python、AI Kids 等。静态脚本中出现注册、调用或能力探测，只能说明存在相应代码路径。具体页面会按工具类型、版本和使用场景选择调用。旧源码中 `checkWebInited` 是公开入口，仓内未找到其调用方。

## 逐方法查询

每行使用完整方法名，源码位置按本轮核对的旧仓库文件行号标注。目录见[源码路径](#源码路径)。出站的“异步回调”表示旧原生侧提供了接收结果的路径，调用者可以忽略结果。“异步通知”表示对应发送路径无需等候结果。

### application

旧版 `applicationPostEventNoOnMessage` 将方法名直接拼到命名空间，`applicationPostAsyncEvent` 则使用 `onMessage`，见 `CppWebViewOnMessage.kt:36–69`。配置、加载和保存存在重载，表内各列一个代表调用点。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `application.aiCameraAvailable` | 入站 | 同步 | 预加载时上报 AI 摄像头是否可用 | `WebViewExtManager.kt:116` |
| `application.finish` | 入站 | 同步 | 通知预加载结束 | `WebViewExtManager.kt:148` |
| `application.setUserData` | 出站 | 异步回调 | 向网页传入用户信息 | `CppApplicationJsApi.kt:66` |
| `application.loadWork` | 出站 | 异步回调 | 按作品 ID、课程地址或文件地址加载作品 | `CppApplicationJsApi.kt:117` |
| `application.saveWork` | 出站 | 异步回调 | 要求网页保存作品 | `CppApplicationJsApi.kt:205` |
| `application.setConfigurations` | 出站 | 异步回调 | 更新工具配置 | `CppApplicationJsApi.kt:328` |
| `application.setMaterialConfigs` | 出站 | 异步回调 | 配置素材 | `CppApplicationJsApi.kt:496` |
| `application.exportWork` | 出站 | 异步回调 | 导出作品 | `CppApplicationJsApi.kt:536` |
| `application.addMaterials` | 出站 | 异步回调 | 添加角色和场景素材 | `CppApplicationJsApi.kt:440` |
| `application.executeRegExp` | 出站 | 异步回调 | 执行正则表达式 | `CppApplicationJsApi.kt:194` |
| `application.shareWork` | 出站 | 异步回调 | 分享作品 | `CppApplicationJsApi.kt:246` |
| `application.playWork` | 出站 | 异步通知 | 启动作品运行 | `CppApplicationJsApi.kt:255` |
| `application.stopWork` | 出站 | 异步通知 | 停止作品运行 | `CppApplicationJsApi.kt:261` |
| `application.setWork` | 出站 | 异步回调 | 设置作品内容 | `CppApplicationJsApi.kt:268` |
| `application.getSidebarButtonRect` | 出站 | 异步回调 | 查询侧栏按钮矩形 | `CppApplicationJsApi.kt:302` |
| `application.getSidebarImPosition` | 出站 | 异步回调 | 查询侧栏 IM 位置 | `CppApplicationJsApi.kt:312` |
| `application.getConfigurations` | 出站 | 异步回调 | 按名称查询配置 | `CppApplicationJsApi.kt:373` |
| `application.checkIfCurrentWoodProjectEmpty` | 出站 | 异步回调 | 检查当前 Wood 工程是否为空 | `CppApplicationJsApi.kt:381` |
| `application.checkIfCurrentWoodProjectChanged` | 出站 | 异步回调 | 检查当前 Wood 工程是否已修改 | `CppApplicationJsApi.kt:390` |
| `application.getCurrentUploadedWoodProject` | 出站 | 异步回调 | 获取当前上传的 Wood 工程 | `CppApplicationJsApi.kt:398` |
| `application.setCurrentProjectOpenFile` | 出站 | 异步回调 | 指定当前工程打开的文件 | `CppApplicationJsApi.kt:410` |
| `application.setOjCode` | 出站 | 异步回调 | 写入在线判题代码 | `PythonOJApplicationJsApi.kt:16` |
| `application.getOjCode` | 出站 | 异步回调 | 读取在线判题代码 | `PythonOJApplicationJsApi.kt:26` |
| `application.onlineJudge` | 出站 | 异步回调 | 发起在线判题 | `PythonOJApplicationJsApi.kt:41` |
| `application.resetEditorStatus` | 出站 | 异步回调 | 重置编辑器状态 | `PythonOJApplicationJsApi.kt:49` |
| `application.removeConfigurations` | 出站 | 异步回调 | 移除指定配置项 | `CppApplicationJsApi.kt:362` |
| `application.onMessage` | 出站 | 异步回调 | 发送二级消息，如修改时间查询或蓝牙发现结果 | `CppWebViewOnMessage.kt:55` |
| `application.onPlayerMessage` | 出站 | 异步回调 | 向播放器发送消息 | `CppPlayerOnMessageCallWeb.kt:21` |
| `application.getAiTutorParam` | 出站 | 异步回调 | 获取 AI 辅导参数 | `CppToolsManagerBusiness.kt:604` |
| `application.getAiMatchTimeLimit` | 出站 | 异步回调 | 查询 AI 匹配时间限制 | `CTConstPostMessage.kt:5` |
| `application.setAiTutorStatus` | 出站 **补录** | 异步回调 | 设置 AI 辅导状态 | `CppToolsManagerBusiness.kt:621` |
| `application.checkInited` | 出站 **补录** | 异步回调 | 检查网页是否已初始化 | `CppWebViewBase.kt:345` |
| `application.resetSidebarTaskStatus` | 出站 **补录** | 异步回调 | 重置侧栏任务状态 | `CppToolsManagerBusiness.kt:355` |
| `application.getSidebarButtonStatus` | 出站 **补录** | 异步回调 | 读取侧栏按钮状态 | `CppToolsManagerBusiness.kt:373` |
| `application.setSidebarTaskContent` | 出站 **补录** | 异步回调 | 设置侧栏任务内容 | `CppToolsManagerBusiness.kt:391` |
| `application.stopSidebarTaskMedia` | 出站 **补录** | 异步回调 | 停止侧栏任务媒体 | `CppToolsManagerBusiness.kt:407` |
| `application.getWorkStatus` | 出站 **补录** | 异步回调 | 查询作品状态 | `CppToolsManagerBusiness.kt:424` |
| `application.resetWorkStatus` | 出站 **补录** | 异步回调 | 重置作品状态 | `CppToolsManagerBusiness.kt:440` |
| `application.getDeviceInUse` | 出站 **补录** | 异步回调 | 直接查询设备占用，仅 Python 分支 | `CppToolsManagerBusiness.kt:535` |
| `application.getWorkSnapshot` | 出站 **补录** | 异步回调 | 获取作品快照 | `CppToolsManagerBusiness.kt:588` |

### files

`files.captureImage` 和 `files.addCameraImage` 属于不同的旧接口，前者使用拍照监听器，后者处理素材拍摄。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `files.addAiImage` | 入站 | 异步回调 | 添加 AI 图片素材 | `CppFileJsApi.kt:181` |
| `files.addImages` | 入站 | 异步回调 | 添加图片素材 | `CppFileJsApi.kt:227` |
| `files.selectImage` | 入站 | 异步回调 | 选择图片 | `CppFileJsApi.kt:346` |
| `files.read` | 入站 | 异步回调 | 读取文件 | `CppFileJsApi.kt:444` |
| `files.write` | 入站 | 异步回调 | 写入文件 | `CppFileJsApi.kt:472` |
| `files.fileExists` | 入站 | 异步回调 | 查询文件是否存在 | `CppFileJsApi.kt:537` |
| `files.readFilesOfDirectory` | 入站 | 异步回调 | 列出目录中的文件 | `CppFileJsApi.kt:550` |
| `files.deleteFilesAtPath` | 入站 | 异步回调 | 删除指定路径下的文件 | `CppFileJsApi.kt:572` |
| `files.copyMediaPipeFiles` | 入站 | 异步回调 | 复制 MediaPipe 资源 | `CppFileJsApi.kt:589` |
| `files.downloadImageBase64` | 入站 | 异步回调 | 将网页传入的 Base64 图片保存至相册 | `CppFileJsApiAI.kt:33` |
| `files.captureImage` | 入站 | 异步回调 | 请求宿主拍照并返回图片地址 | `CppFileJsApi.kt:625` |
| `files.addCameraImage` | 入站 | 异步回调 | 拍摄角色或场景素材 | `CppFileJsApi.kt:679` |
| `files.writeToCurrentToolPath` | 入站 | 异步回调 | 写入当前工具目录 | `CppFileJsApi.kt:735` |
| `files.readFromCurrentToolPath` | 入站 | 异步回调 | 读取当前工具目录中的文件 | `CppFileJsApi.kt:746` |
| `files.getStorageDir` | 入站 | 同步 | 获取存储目录地址 | `CppFileJsApi.kt:524` |
| `files.getBundleDir` | 入站 | 同步 | 获取资源包根地址 | `CppFileJsApi.kt:619` |

### recorder

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `recorder.startRecordAutoCheckPermission` | 入站 | 异步回调 | 检查权限后请求录音 | `CppRecordJsApi.kt:65` |
| `recorder.startRecord` | 入站 | 异步回调 | 开始录音 | `CppRecordJsApi.kt:189` |
| `recorder.stopRecord` | 入站 | 异步回调 | 停止录音 | `CppRecordJsApi.kt:253` |
| `recorder.getPermission` | 入站 | 异步回调 | 请求录音权限 | `CppRecordJsApi.kt:269` |
| `recorder.getPermissionWithoutRejectDialog` | 入站 | 异步回调 | 请求录音权限且不显示拒绝提示框 | `CppRecordJsApi.kt:303` |
| `recorder.enableVoiceDetection` | 入站 | 异步回调 | 开启声音检测 | `CppRecordJsApi.kt:338` |
| `recorder.disableVoiceDetection` | 入站 | 异步回调 | 关闭声音检测 | `CppRecordJsApi.kt:361` |
| `recorder.checkPermission` | 入站 | 异步回调 | 检查录音权限 | `CppRecordJsApiAi.kt:31` |
| `recorder.goAppPermissionSettings` | 入站 | 异步回调 | 引导用户设置应用权限 | `CppRecordJsApiAi.kt:63` |
| `recorder.canRecord` | 入站 | 异步回调 | 查询当前能否录音 | `CppRecordJsApi.kt:404` |
| `recorder.startRecordStream` | 入站 | 异步回调 | 开启流式录音 | `CppRecordJsApiAi.kt:99` |
| `recorder.stopRecordStream` | 入站 | 异步回调 | 停止流式录音 | `CppRecordJsApiAi.kt:115` |

### bluetooth

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `bluetooth.discover` | 入站 | 异步回调 | 按条件扫描外设 | `CTJsObBluetooth.kt:174` |
| `bluetooth.isConnect` | 入站 | 异步回调 | 查询连接状态 | `CTJsObBluetooth.kt:236` |
| `bluetooth.connect` | 入站 | 异步回调 | 连接外设 | `CTJsObBluetooth.kt:265` |
| `bluetooth.disconnect` | 入站 | 异步回调 | 断开连接 | `CTJsObBluetooth.kt:347` |
| `bluetooth.write` | 入站 | 异步回调 | 写入特征值 | `CTJsObBluetooth.kt:361` |
| `bluetooth.read` | 入站 | 异步回调 | 读取特征值 | `CTJsObBluetooth.kt:375` |
| `bluetooth.enableNotifications` | 入站 | 异步回调 | 设置特征值通知 | `CTJsObBluetooth.kt:395` |
| `bluetooth.readRssi` | 入站 | 异步回调 | 读取信号强度 | `CTJsObBluetooth.kt:409` |
| `bluetooth.stopDiscover` | 入站 | 异步回调 | 停止扫描 | `CTJsObBluetooth.kt:421` |
| `bluetooth.getPermissionState` | 入站 | 异步回调 | 查询蓝牙权限状态 | `CTJsObBluetooth.kt:430` |
| `bluetooth.gotoSystemSettings` | 入站 | 异步回调 | 打开系统设置 | `CTJsObBluetooth.kt:505` |

### events

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `events.onAsync` | 入站 | 异步回调 | 异步上报工具事件 | `CppEventsJsApi.kt:41` |
| `events.setReturnButtonVisible` | 入站 | 异步回调 | 设置返回按钮可见性 | `CppEventsJsApi.kt:50` |
| `events.getSafeAreaTopBarHeight` | 入站 | 异步回调 | 查询顶部安全区高度 | `CppEventsJsApi.kt:63` |
| `events.on` | 入站 | 同步 | 同步上报工具事件 | `CppEventsJsApi.kt:32` |

### syncInternal

握手方向与内部事件上报方向相反。`dispatchHandshake` 由原生发起，网页向原生上报事件时调用 `on`。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `syncInternal.getCreateStartTime` | 入站 | 异步回调 | 查询创建起始时间 | `CppSyncInternalJsApi.kt:76` |
| `syncInternal.on` | 入站 | 同步 | 上报内部事件，如 CONFIG_SDK | `CppSyncInternalJsApi.kt:67` |
| `syncInternal.dispatchHandshake` | 出站 | 异步回调 | 发起握手 | `CppSyncInternalJsApi.kt:53` |

### device

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `device.getSafeAreaTopBarHeight` | 入站 | 异步回调 | 查询顶部安全区高度 | `CppDeviceJsApi.kt:76` |
| `device.setInterfaceOrientation` | 入站 | 异步回调 | 设置界面方向 | `CppDeviceJsApi.kt:130` |
| `device.enableTiltDetection` | 入站 | 异步回调 | 启用倾斜检测 | `CppDeviceJsApi.kt:146` |
| `device.disableTiltDetection` | 入站 | 异步回调 | 停用倾斜检测 | `CppDeviceJsApi.kt:153` |
| `device.getCameraPermission` | 入站 | 异步回调 | 请求相机权限 | `CppDeviceJsApi.kt:160` |
| `device.getDeviceInfo` | 入站 | 异步回调 | 获取设备信息 | `CppDeviceJsApi.kt:212` |
| `device.readText` | 入站 | 异步回调 | 读取剪贴板文本 | `CppDeviceJsApi.kt:223` |
| `device.writeText` | 入站 | 异步回调 | 写入剪贴板文本 | `CppDeviceJsApi.kt:238` |
| `device.isWebViewRenderGone` | 入站 | 异步回调 | 查询 WebView 渲染进程是否退出 | `CppDeviceJsApi.kt:252` |
| `device.getWebviewStatus` | 入站 | 异步回调 | 查询渲染进程退出时间戳 | `CppDeviceJsApi.kt:266` |
| `device.getCameraStatusAsync` | 入站 | 异步回调 | 异步查询相机状态 | `CppDeviceJsApi.kt:338` |
| `device.getNetworkState` | 入站 | 同步 | 查询网络状态 | `CppDeviceJsApi.kt:278` |
| `device.getCameraStatus` | 入站 | 同步 | 同步查询相机状态 | `CppDeviceJsApi.kt:290` |

### audio

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `audio.play` | 入站 | 异步回调 | 播放音频 | `CppAudioJsApi.kt:58` |
| `audio.stop` | 入站 | 异步回调 | 停止指定音频 | `CppAudioJsApi.kt:143` |
| `audio.stopAll` | 入站 | 异步回调 | 停止全部音频 | `CppAudioJsApi.kt:155` |
| `audio.editAudio` | 入站 | 异步回调 | 打开音频编辑功能 | `CppAudioJsApi.kt:164` |
| `audio.playStream` | 入站 | 异步回调 | 播放音频流 | `CppAudioJsApiAi.kt:14` |
| `audio.stopStream` | 入站 | 异步回调 | 停止播放音频流 | `CppAudioJsApiAi.kt:21` |

### dialog

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `dialog.openInputDialog` | 入站 | 异步回调 | 打开输入框 | `CppDialogJsApi.kt:41` |
| `dialog.openInputDialogWithConfig` | 入站 | 异步回调 | 按配置打开输入框 | `CppDialogJsApi.kt:51` |
| `dialog.openInputDialogWithConfigArray` | 入站 | 异步回调 | 按多项配置打开输入框 | `CppDialogJsApi.kt:61` |
| `dialog.openWebBrowserWithConfig` | 入站 | 异步回调 | 按配置打开浏览器 | `CppDialogJsApi.kt:71` |
| `dialog.openListEditorDialog` | 入站 | 异步回调 | 打开列表编辑框 | `CppDialogJsApi.kt:80` |
| `dialog.showToast` | 入站 | 异步回调 | 显示短提示 | `CppDialogJsApi.kt:113` |

### account

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `account.bindPhone` | 入站 | 异步回调 | 绑定手机号 | `CppAccountJsApi.kt:31` |
| `account.login` | 入站 | 异步回调 | 请求登录 | `CppAccountJsApi.kt:43` |
| `account.getUserData` | 入站 | 异步回调 | 请求宿主提供用户信息 | `CppAccountJsApi.kt:54` |

### network

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `network.jsonFetch` | 入站 | 异步回调 | 发起 JSON 请求 | `NetworkJsApi.kt:79` |
| `network.fileUpload` | 入站 | 异步回调 | 上传文件 | `NetworkJsApi.kt:217` |

### video

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `video.play` | 入站 | 异步回调 | 播放视频 | `VideoJsApi.kt:27` |

### socketIO

同一方法名在 `AIKidsConnectJsApi` 中接收网页消息，也由 `CppWebViewOnMessage` 主动调用网页。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `socketIO.connect` | 入站 | 异步回调 | 建立 AI Kids 连接 | `AIKidsConnectJsApi.kt:25` |
| `socketIO.disconnect` | 入站 | 异步回调 | 断开 AI Kids 连接 | `AIKidsConnectJsApi.kt:39` |
| `socketIO.beginSystemAsk` | 入站 | 异步回调 | 开始首次系统问答 | `AIKidsConnectJsApi.kt:47` |
| `socketIO.onMessage` | 双向 | 异步回调 | 网页发送通用事件，原生回推问答事件 | `AIKidsConnectJsApi.kt:55`、`CppWebViewOnMessage.kt:107` |

### camera

旧仓将 `WoodCameraJsApi` 类定义在 `WoodCameraJsApiX.kt` 中。关闭对话框由 `CppToolsManagerBusiness.kt:216` 触发。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `camera.start` | 入站 | 异步回调 | 启动相机 | `WoodCameraJsApiX.kt:52` |
| `camera.switchOrientation` | 入站 | 异步回调 | 切换相机方向 | `WoodCameraJsApiX.kt:97` |
| `camera.capture` | 入站 | 异步回调 | 拍摄图像 | `WoodCameraJsApiX.kt:132` |
| `camera.close` | 入站 | 异步回调 | 关闭相机 | `WoodCameraJsApiX.kt:155` |
| `camera.setRotation` | 入站 | 异步回调 | 设置旋转角度 | `WoodCameraJsApiX.kt:173` |
| `camera.closeDialog` | 出站 **补录** | 异步回调 | 通知网页关闭相机对话框 | `CppWebViewOnMessage.kt:182` |

### handcamera

`RecognizeJsApiJdcr.kt:182` 探测网页能力，随后在第 274、290 行选择通知版本，第 364 行发往网页。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `handcamera.setConfig` | 入站 | 异步回调 | 配置手势识别 | `RecognizeJsApiJdcr.kt:103` |
| `handcamera.openCamera` | 入站 | 异步回调 | 打开识别相机 | `RecognizeJsApiJdcr.kt:110` |
| `handcamera.updateCamera` | 入站 | 异步回调 | 更新相机参数 | `RecognizeJsApiJdcr.kt:129` |
| `handcamera.switchOrientation` | 入站 | 异步回调 | 切换相机方向 | `RecognizeJsApiJdcr.kt:141` |
| `handcamera.setRotation` | 入站 | 异步回调 | 设置旋转角度 | `RecognizeJsApiJdcr.kt:154` |
| `handcamera.closeCamera` | 入站 | 异步回调 | 关闭识别相机 | `RecognizeJsApiJdcr.kt:166` |
| `handcamera.enableNotify` | 入站 | 异步回调 | 配置识别结果通知 | `RecognizeJsApiJdcr.kt:180` |
| `handcamera.onGesture` | 出站 **补录** | 异步通知 | 发送手势识别结果 | `RecognizeJsApiJdcr.kt:53` |
| `handcamera.onGestureV2` | 出站 **补录** | 异步通知 | 发送新版手势识别结果 | `RecognizeJsApiJdcr.kt:54` |
| `handcamera.onPosition` | 出站 **补录** | 异步通知 | 发送位置坐标 | `RecognizeJsApiJdcr.kt:55` |
| `handcamera.onPositionV2` | 出站 **补录** | 异步通知 | 发送新版位置坐标 | `RecognizeJsApiJdcr.kt:56` |

### bcmpet

关键词事件经 `BcmPetChat.kt:620` 传到 `CppToolsManagerBusiness.kt:488`，使用完整的事件名调用网页。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `bcmpet.setEmotionConfig` | 入站 | 异步回调 | 设置表情配置 | `BcmPetJsApi.kt:69` |
| `bcmpet.loadAssets` | 入站 | 异步回调 | 加载资源 | `BcmPetJsApi.kt:101` |
| `bcmpet.show` | 入站 | 异步回调 | 显示宠物 | `BcmPetJsApi.kt:117` |
| `bcmpet.hide` | 入站 | 异步回调 | 隐藏宠物 | `BcmPetJsApi.kt:189` |
| `bcmpet.chatStart` | 入站 | 异步回调 | 开始对话 | `BcmPetChat.kt:98` |
| `bcmpet.chatPlayAudio` | 入站 | 异步回调 | 播放对话音频 | `BcmPetChat.kt:130` |
| `bcmpet.chatEnd` | 入站 | 异步回调 | 结束对话 | `BcmPetChat.kt:137` |
| `bcmpet.setKeywordConfig` | 入站 | 异步回调 | 配置关键词识别 | `BcmPetChat.kt:149` |
| `bcmpet.hearStart` | 入站 | 异步回调 | 开始监听关键词 | `BcmPetChat.kt:195` |
| `bcmpet.hearStop` | 入站 | 异步回调 | 停止监听关键词 | `BcmPetChat.kt:230` |
| `bcmpet.exit` | 出站 **补录** | 异步回调 | 通知宠物退出 | `CppToolsManagerBusiness.kt:452` |
| `bcmpet.chatEvent` | 出站 **补录** | 异步回调 | 通知对话退出 | `CppToolsManagerBusiness.kt:475` |
| `bcmpet.chatEventV2` | 出站 **补录** | 异步回调 | 发送新版对话事件 | `CppToolsManagerBusiness.kt:465` |
| `bcmpet.onHearKeyword` | 出站 **补录** | 异步回调 | 通知命中关键词 | `BcmPetChat.kt:614` |
| `bcmpet.onHearKeywordTimeout` | 出站 **补录** | 异步回调 | 通知监听超时 | `BcmPetChat.kt:606` |

### audioStream

`CTWSManager.kt:552` 按状态选择消息名，再发送任务 ID、状态及原因。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `audioStream.openSocket` | 入站 | 异步回调 | 打开音频流连接 | `JSOAudioStream.kt:43` |
| `audioStream.sendMessage` | 入站 | 异步回调 | 发送消息 | `JSOAudioStream.kt:82` |
| `audioStream.closeSocket` | 入站 | 异步回调 | 关闭连接 | `JSOAudioStream.kt:94` |
| `audioStream.playAudio` | 入站 | 异步回调 | 按任务播放音频 | `JSOAudioStream.kt:107` |
| `audioStream.playAudioCache` | 入站 | 异步回调 | 播放缓存音频 | `JSOAudioStream.kt:132` |
| `audioStream.stopAudio` | 入站 | 异步回调 | 停止音频播放 | `JSOAudioStream.kt:179` |
| `audioStream.stopTask` | 入站 | 异步回调 | 停止指定任务 | `JSOAudioStream.kt:200` |
| `audioStream.stopAllTasks` | 入站 | 异步回调 | 停止所有任务 | `JSOAudioStream.kt:222` |
| `audioStream.onChatMessage` | 出站 **补录** | 异步通知 | 通知对话连接或流状态 | `CTWSManager.kt:484` |
| `audioStream.onPlayerMessage` | 出站 **补录** | 异步通知 | 通知播放器状态 | `CTWSManager.kt:526` |

### common

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `common.getCourseInfo` | 入站 | 异步回调 | 读取课程信息 | `CTJsObCommon.kt:29` |
| `common.getNewWorkMode` | 入站 | 异步回调 | 获取新作品模式 | `CTJsObCommon.kt:37` |
| `common.getToolsPageVisible` | 入站 | 异步回调 | 查询工具页可见性 | `CTJsObCommon.kt:43` |

### python

两项是兼容目录保留的历史占位。旧 `PythonJsApiBase.kt` 中的注解和方法体都已注释，`PythonJsApi.kt:12` 声明空命名空间。旧原生出站的 `CppWebViewCallHandlerPython.kt:33、40` 使用未加前缀的 `postMessage`、`asyncPostMessage`，不能据此将 `python.*` 判为双向。

| 完整方法名 | 方向 | 调用方式 | 旧版用途 | 旧源码 |
| --- | --- | --- | --- | --- |
| `python.asyncPostMessage` | 入站 | 异步回调 | 历史异步消息占位 | `PythonJsApiBase.kt:49` |
| `python.postMessage` | 入站 | 同步 | 历史同步消息占位 | `PythonJsApiBase.kt:21` |

## 源码路径

以旧仓 `tools-sdk-android/toolssdk/src/main/java/com/codemao/toolssdk/` 为根。旧 Android 在 `CppJavaScriptObjectManagerBase.kt:86–105` 组织业务对象注册，`DWebView.java:124–148` 按签名区分同步和异步。出站的命名空间拼接与可选回调见 `CppWebViewCallHandler.kt:294–328`。

| 相对目录 | 文件 |
| --- | --- |
| `cpp/callweb/` | `CppPlayerOnMessageCallWeb.kt` |
| `cpp/consts/` | `CTConstPostMessage.kt` |
| `cpp/jsobjects/` | `CppJavaScriptObjectManagerBase.kt` |
| `cpp/jsobjects/network/` | `NetworkJsApi.kt` |
| `cpp/jsobjects/objects/` | `BcmPetChat.kt`、`BcmPetJsApi.kt`、`CppAccountJsApi.kt`、`CppDeviceJsApi.kt`、`CppDialogJsApi.kt`、`CppEventsJsApi.kt`、`CppSyncInternalJsApi.kt`、`RecognizeJsApiJdcr.kt`、`VideoJsApi.kt`、`WoodCameraJsApiX.kt` |
| `cpp/jsobjects/objects/application/` | `CppApplicationJsApi.kt`、`PythonOJApplicationJsApi.kt` |
| `cpp/jsobjects/objects/audio/` | `CppAudioJsApi.kt`、`CppAudioJsApiAi.kt` |
| `cpp/jsobjects/objects/file/` | `CppFileJsApi.kt`、`CppFileJsApiAI.kt` |
| `cpp/jsobjects/objects/record/` | `CppRecordJsApi.kt`、`CppRecordJsApiAi.kt` |
| `cpp/jsobjects/objects/socket/` | `AIKidsConnectJsApi.kt` |
| `cpp/manager/business/` | `CppToolsManagerBusiness.kt` |
| `cpp/view/` | `CppWebViewBase.kt`、`CppWebViewCallHandler.kt`、`CppWebViewCallHandlerPython.kt`、`CppWebViewOnMessage.kt` |
| `evolving/android/websocket/` | `CTWSManager.kt` |
| `evolving/web/callnative/jsobs/` | `CTJsObBluetooth.kt`、`CTJsObCommon.kt` |
| `evolving/web/jso/` | `JSOAudioStream.kt` |
| `evolving/web/webview/` | `DWebView.java` |
| `manager/` | `WebViewExtManager.kt` |
| `python/jsobjects/` | `PythonJsApi.kt`、`PythonJsApiBase.kt` |
