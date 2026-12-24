# KN 的 JSAPI 实现状态

本页按 **KN Demo 的业务行为** 评估 Android 和 iOS。依据为 2026-12-24 当前工作区、[旧版逐项索引](JSAPI旧版索引.md)、[协议与功能域](toolbridge-api-inventory.md)及[运行记录](维护与验证.md)。平台库已有能力、方法名称登记、编译成功和短提示各自只证明对应环节。

## 一页结论

| 平台 | 完整实现 | 部分实现 | 未实现 | 去重方法名 |
| --- | ---: | ---: | ---: | ---: |
| Android KN | 2 | 45 | 121 | 168 |
| iOS KN | 2 | 44 | 122 | 168 |

这里评估的是使用者要完成的事情。旧源码说明网页可能怎样调用，功能验收看实际结果。内部类、调用层级、视觉样式和埋点是否相同不参与评级。

- **完整实现**表示当前承诺的场景有完整输入、结果和验证证据。`syncInternal.getCreateStartTime` 可在本轮首次读取创建时间，再次读取返回空业务对象。`dialog.showToast` 能在前台显示短消息并回包，两端均已看到实际提示，展示最多 160 个字符。完整仅针对这两个明确场景。
- **部分实现**已有业务行为，仍有范围限制或关键场景待验。双端共有 43 个部分实现的入站方法，另有 1 个部分实现的出站方法。Android 额外提供网络状态快照。新增能力详见[输入与列表](输入与列表.md)、[文件能力](文件能力.md)及[系统能力](系统能力.md)。设备方法的参数、调用样例和手工验收见[设备接入与验收](设备接入与验收.md)。
- **未实现**表示当前 KN 缺少该业务。入站的占位处理器只提示、记录日志并返回 `5000 / TOOL_BRIDGE_UNSUPPORTED`，不登录、读文件、发送网络请求或启动设备。出站可通过通用入口按名称发送，缺少相应业务编排或网页端结果证据时仍列未实现。

### 为什么界面是 169 条

| 方向 | Android | iOS |
| --- | --- | --- |
| 网页调原生，共 117 | 46 个有业务处理，71 个占位 | 45 个有业务处理，72 个占位 |
| 原生调网页，共 52 | 1 个部分实现，51 个缺业务闭环 | 同 Android |
| 双向重名 | `socketIO.onMessage` 在两个方向都未实现业务 | 同 Android |

面板按方向显示 117 + 52 条。本表将双向同名合并为一行。两端都启用了会话文件和普通作品模式。宿主提供真实课程数据后，`common.getCourseInfo` 也能由实际处理器接收。正式绑定默认关闭占位，Demo 的 `hasNativeMethod` 表示存在调用入口。验收时还要检查业务状态及结果。

## 逐方法对照

可直接搜索带命名空间的完整方法名。按同一行的方向到[旧版索引](JSAPI旧版索引.md)查原始回调形式、代码文件和行号。使用方法见[接入指南](接入指南.md)。

### application

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `application.aiCameraAvailable` | 入站 | 部分实现 | 部分实现 | 已解析 available，当前 Demo 仅记录结果，未由此控制编辑器入口。 |
| `application.finish` | 入站 | 未实现 | 未实现 | 仅占位。待接入通知预加载结束。 |
| `application.setUserData` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入向网页传入用户信息。 |
| `application.loadWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入按作品 ID、课程地址或文件地址加载作品。 |
| `application.saveWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入要求网页保存作品。 |
| `application.setConfigurations` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入更新工具配置。 |
| `application.setMaterialConfigs` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入配置素材。 |
| `application.exportWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入导出作品。 |
| `application.addMaterials` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入添加角色和场景素材。 |
| `application.executeRegExp` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入执行正则表达式。 |
| `application.shareWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入分享作品。 |
| `application.playWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入启动作品运行。 |
| `application.stopWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入停止作品运行。 |
| `application.setWork` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入设置作品内容。 |
| `application.getSidebarButtonRect` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入查询侧栏按钮矩形。 |
| `application.getSidebarImPosition` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入查询侧栏 IM 位置。 |
| `application.getConfigurations` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入按名称查询配置。 |
| `application.checkIfCurrentWoodProjectEmpty` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入检查当前 Wood 工程是否为空。 |
| `application.checkIfCurrentWoodProjectChanged` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入检查当前 Wood 工程是否已修改。 |
| `application.getCurrentUploadedWoodProject` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入获取当前上传的 Wood 工程。 |
| `application.setCurrentProjectOpenFile` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入指定当前工程打开的文件。 |
| `application.setOjCode` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入写入在线判题代码。 |
| `application.getOjCode` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入读取在线判题代码。 |
| `application.onlineJudge` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发起在线判题。 |
| `application.resetEditorStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入重置编辑器状态。 |
| `application.removeConfigurations` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入移除指定配置项。 |
| `application.onMessage` | 出站 | 部分实现 | 部分实现 | 已验证 last_work_change_time 和华为端 completeText 积木回写，已接 peripheral 发送路径，其他消息逐项待验。 |
| `application.onPlayerMessage` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入向播放器发送消息。 |
| `application.getAiTutorParam` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入获取 AI 辅导参数。 |
| `application.getAiMatchTimeLimit` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入查询 AI 匹配时间限制。 |
| `application.setAiTutorStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入设置 AI 辅导状态。 |
| `application.checkInited` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入检查网页是否已初始化。 |
| `application.resetSidebarTaskStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入重置侧栏任务状态。 |
| `application.getSidebarButtonStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入读取侧栏按钮状态。 |
| `application.setSidebarTaskContent` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入设置侧栏任务内容。 |
| `application.stopSidebarTaskMedia` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入停止侧栏任务媒体。 |
| `application.getWorkStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入查询作品状态。 |
| `application.resetWorkStatus` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入重置作品状态。 |
| `application.getDeviceInUse` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入直接查询设备占用，仅 Python 分支。 |
| `application.getWorkSnapshot` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入获取作品快照。 |

### files

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `files.addAiImage` | 入站 | 未实现 | 未实现 | 仅占位。待接入添加 AI 图片素材。 |
| `files.addImages` | 入站 | 未实现 | 未实现 | 仅占位。待接入添加图片素材。 |
| `files.selectImage` | 入站 | 未实现 | 未实现 | 仅占位。待接入选择图片。 |
| `files.read` | 入站 | 部分实现 | 部分实现 | 按会话路径读取原样文本，返回 body.dataUrl，限当前内存，不读取任意本机路径。 |
| `files.write` | 入站 | 部分实现 | 部分实现 | 写入会话文本，单项最多 24 KiB，关闭作品后清空，未持久化。 |
| `files.fileExists` | 入站 | 部分实现 | 部分实现 | 查询会话文件和推导出的目录，存在返回 2000，缺失返回 7143。不查询本机文件系统。 |
| `files.readFilesOfDirectory` | 入站 | 部分实现 | 部分实现 | 列出会话目录的直接子项，网页读取 body.body.fileNames。没有空目录持久化。 |
| `files.deleteFilesAtPath` | 入站 | 部分实现 | 部分实现 | 仅能删除本轮文件或子目录，先校验全部路径，禁止删除根目录。 |
| `files.copyMediaPipeFiles` | 入站 | 未实现 | 未实现 | 仅占位。待接入复制 MediaPipe 资源。 |
| `files.downloadImageBase64` | 入站 | 未实现 | 未实现 | 仅占位。待接入将网页传入的 Base64 图片保存至相册。 |
| `files.captureImage` | 入站 | 未实现 | 未实现 | 仅占位。待接入请求宿主拍照并返回图片地址。 |
| `files.addCameraImage` | 入站 | 部分实现 | 部分实现 | 手动快门，回传受限大小的 JPEG data URI，不保存或上传。 |
| `files.writeToCurrentToolPath` | 入站 | 部分实现 | 部分实现 | 按相对名在独立的工具分区保存文本，未做跨会话存储。 |
| `files.readFromCurrentToolPath` | 入站 | 部分实现 | 部分实现 | 同一作品会话按相对名读取 body.content，关闭后失效。 |
| `files.getStorageDir` | 入站 | 部分实现 | 部分实现 | 同步返回 codemaotools://kn-session，本轮内存目录，不提供系统缓存路径。 |
| `files.getBundleDir` | 入站 | 部分实现 | 部分实现 | 同步返回 codemaotools:// 前缀，未对接随包资源读取。 |

### recorder

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `recorder.startRecordAutoCheckPermission` | 入站 | 部分实现 | 部分实现 | 支持无参数及 mode=2，复用短录音，不提供旧编辑页、文件上传或 CDN 地址。 |
| `recorder.startRecord` | 入站 | 部分实现 | 部分实现 | 最长 5 秒，成功后提供本次会话句柄，不产出持久文件。 |
| `recorder.stopRecord` | 入站 | 部分实现 | 部分实现 | 停止当前录音，启动调用独立返回录音结果。 |
| `recorder.getPermission` | 入站 | 部分实现 | 部分实现 | 单次确认后走系统麦克风权限流程，真机授权待验。 |
| `recorder.getPermissionWithoutRejectDialog` | 入站 | 部分实现 | 部分实现 | 仍需本次操作确认。系统拒绝后不再弹应用引导框，真机拒绝路径待验。 |
| `recorder.enableVoiceDetection` | 入站 | 未实现 | 未实现 | 仅占位。待接入开启声音检测。 |
| `recorder.disableVoiceDetection` | 入站 | 未实现 | 未实现 | 仅占位。待接入关闭声音检测。 |
| `recorder.checkPermission` | 入站 | 部分实现 | 部分实现 | 只查麦克风权限，已授权返回 2000，未授权返回 7102。授权分支尚待双端实机验证。 |
| `recorder.goAppPermissionSettings` | 入站 | 部分实现 | 部分实现 | 确认后交给平台打开本应用的设置。返回值仅表示已发起跳转，仍需查询授权结果。 |
| `recorder.canRecord` | 入站 | 部分实现 | 部分实现 | 仅判断本会话录放占用，不代表麦克风已授权。 |
| `recorder.startRecordStream` | 入站 | 未实现 | 未实现 | 仅占位。待接入开启流式录音。 |
| `recorder.stopRecordStream` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止流式录音。 |

### bluetooth

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `bluetooth.discover` | 入站 | 部分实现 | 部分实现 | 限时扫描并去重通知。iOS 需一个服务 UUID，不提供 RSSI。 |
| `bluetooth.isConnect` | 入站 | 未实现 | 未实现 | 仅占位。待接入查询连接状态。 |
| `bluetooth.connect` | 入站 | 未实现 | 未实现 | 仅占位。待接入连接外设。 |
| `bluetooth.disconnect` | 入站 | 未实现 | 未实现 | 仅占位。待接入断开连接。 |
| `bluetooth.write` | 入站 | 未实现 | 未实现 | 仅占位。待接入写入特征值。 |
| `bluetooth.read` | 入站 | 未实现 | 未实现 | 仅占位。待接入读取特征值。 |
| `bluetooth.enableNotifications` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置特征值通知。 |
| `bluetooth.readRssi` | 入站 | 未实现 | 未实现 | 仅占位。待接入读取信号强度。 |
| `bluetooth.stopDiscover` | 入站 | 部分实现 | 部分实现 | 停止扫描并使迟到结果失效。实测为空闲状态停止。 |
| `bluetooth.getPermissionState` | 入站 | 部分实现 | 部分实现 | 确认后检查权限和无线电状态，真实权限流程待验。 |
| `bluetooth.gotoSystemSettings` | 入站 | 部分实现 | 部分实现 | 确认后 Android 区分应用、蓝牙、定位设置。iOS 使用公开入口，只能打开应用设置。 |

### events

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `events.onAsync` | 入站 | 部分实现 | 部分实现 | 与 events.on 共用事件分发和退出确认，异步回包。其他事件业务未全接入。 |
| `events.setReturnButtonVisible` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置返回按钮可见性。 |
| `events.getSafeAreaTopBarHeight` | 入站 | 部分实现 | 部分实现 | 回调返回顶部安全区裸数值，Android 单位 dp，iOS 单位 pt，尚未对照各类机型。 |
| `events.on` | 入站 | 部分实现 | 部分实现 | 记录界面、作品等事件并识别退出请求。其余按钮业务待补。 |

### syncInternal

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `syncInternal.getCreateStartTime` | 入站 | 完整实现 | 完整实现 | 首读返回 timestamp，再读省略已消费字段。每轮会话独立。 |
| `syncInternal.on` | 入站 | 部分实现 | 部分实现 | 处理初始化通知与 CONFIG_SDK。其他内部事件只确认接收。 |
| `syncInternal.dispatchHandshake` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发起握手。 |

### device

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `device.getSafeAreaTopBarHeight` | 入站 | 部分实现 | 部分实现 | Android 返回屏幕切口顶部 dp，iOS 返回当前视图安全区顶部点数，未对照所有机型。 |
| `device.setInterfaceOrientation` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置界面方向。 |
| `device.enableTiltDetection` | 入站 | 未实现 | 未实现 | 仅占位。待接入启用倾斜检测。 |
| `device.disableTiltDetection` | 入站 | 未实现 | 未实现 | 仅占位。待接入停用倾斜检测。 |
| `device.getCameraPermission` | 入站 | 部分实现 | 部分实现 | 确认后调用系统权限库，授权后的回调待验。 |
| `device.getDeviceInfo` | 入站 | 部分实现 | 部分实现 | 仅返回系统名和非预加载标记，不提供账号、序列号和设备标识。 |
| `device.readText` | 入站 | 部分实现 | 部分实现 | 原生确认后可读系统剪贴板纯文本，拒绝返回 10000 和空 content。真机仅验证拒绝。 |
| `device.writeText` | 入站 | 部分实现 | 部分实现 | 原生确认后覆盖系统剪贴板，接收字符串。真实写入未验证。 |
| `device.isWebViewRenderGone` | 入站 | 未实现 | 未实现 | 仅占位。待接入查询 WebView 渲染进程是否退出。 |
| `device.getWebviewStatus` | 入站 | 未实现 | 未实现 | 仅占位。待接入查询渲染进程退出时间戳。 |
| `device.getCameraStatusAsync` | 入站 | 部分实现 | 部分实现 | 仅检查本会话相机任务，不保证摄像头可用。 |
| `device.getNetworkState` | 入站 | 部分实现 | 未实现 | Android 仅返回打开页面时的网络快照，网络改变后须新建会话。 |
| `device.getCameraStatus` | 入站 | 未实现 | 未实现 | 仅占位。待接入同步查询相机状态。 |

### audio

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `audio.play` | 入站 | 部分实现 | 部分实现 | 只回放本会话最近一段录音。按需通知 Playing 和终态，未支持连续进度或外部 URL。 |
| `audio.stop` | 入站 | 部分实现 | 部分实现 | 按 id 停止本会话回放，不接管其他播放源。 |
| `audio.stopAll` | 入站 | 部分实现 | 部分实现 | 停止本会话回放，不影响其他页面和播放器。 |
| `audio.editAudio` | 入站 | 未实现 | 未实现 | 仅占位。待接入打开音频编辑功能。 |
| `audio.playStream` | 入站 | 未实现 | 未实现 | 仅占位。待接入播放音频流。 |
| `audio.stopStream` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止播放音频流。 |

### dialog

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `dialog.openInputDialog` | 入站 | 部分实现 | 部分实现 | 共用 CMP 文本框，经 completeText 交还编辑器，校验失败保留草稿。华为对话积木已回写，其他场景待验。 |
| `dialog.openInputDialogWithConfig` | 入站 | 部分实现 | 部分实现 | 单组配置和文本输入，完成后等待网页校验。配置组合和真机兼容性待验。 |
| `dialog.openInputDialogWithConfigArray` | 入站 | 部分实现 | 部分实现 | 多组配置、子选项与输入共用表单，未覆盖所有配置组合。 |
| `dialog.openWebBrowserWithConfig` | 入站 | 部分实现 | 部分实现 | 校验 HTTPS 外链并显示域名，原生确认后交给系统。没有内嵌浏览器或自定义导航栏。 |
| `dialog.openListEditorDialog` | 入站 | 部分实现 | 部分实现 | 共用 CMP 列表增删和编辑，确认或取消回原请求。受 90 秒超时限制。华为与 iOS 模拟器均已收到修改后的列表。 |
| `dialog.showToast` | 入站 | 完整实现 | 完整实现 | 前台短提示，最多 160 个字符。Android 使用 Toast，iOS 在示例底栏短暂显示。 |

### account

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `account.bindPhone` | 入站 | 未实现 | 未实现 | 仅占位。待接入绑定手机号。 |
| `account.login` | 入站 | 未实现 | 未实现 | 仅占位。待接入请求登录。 |
| `account.getUserData` | 入站 | 未实现 | 未实现 | 仅占位。待接入请求宿主提供用户信息。 |

### network

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `network.jsonFetch` | 入站 | 未实现 | 未实现 | 仅占位。待接入发起 JSON 请求。 |
| `network.fileUpload` | 入站 | 未实现 | 未实现 | 仅占位。待接入上传文件。 |

### video

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `video.play` | 入站 | 未实现 | 未实现 | 仅占位。待接入播放视频。 |

### socketIO

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `socketIO.connect` | 入站 | 未实现 | 未实现 | 仅占位。待接入建立 AI Kids 连接。 |
| `socketIO.disconnect` | 入站 | 未实现 | 未实现 | 仅占位。待接入断开 AI Kids 连接。 |
| `socketIO.beginSystemAsk` | 入站 | 未实现 | 未实现 | 仅占位。待接入开始首次系统问答。 |
| `socketIO.onMessage` | 双向 | 未实现 | 未实现 | 入站占位，出站仅登记名称，尚未接入双向问答事件。 |

### camera

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `camera.start` | 入站 | 未实现 | 未实现 | 仅占位。待接入启动相机。 |
| `camera.switchOrientation` | 入站 | 未实现 | 未实现 | 仅占位。待接入切换相机方向。 |
| `camera.capture` | 入站 | 未实现 | 未实现 | 仅占位。待接入拍摄图像。 |
| `camera.close` | 入站 | 未实现 | 未实现 | 仅占位。待接入关闭相机。 |
| `camera.setRotation` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置旋转角度。 |
| `camera.closeDialog` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知网页关闭相机对话框。 |

### handcamera

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `handcamera.setConfig` | 入站 | 未实现 | 未实现 | 仅占位。待接入配置手势识别。 |
| `handcamera.openCamera` | 入站 | 未实现 | 未实现 | 仅占位。待接入打开识别相机。 |
| `handcamera.updateCamera` | 入站 | 未实现 | 未实现 | 仅占位。待接入更新相机参数。 |
| `handcamera.switchOrientation` | 入站 | 未实现 | 未实现 | 仅占位。待接入切换相机方向。 |
| `handcamera.setRotation` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置旋转角度。 |
| `handcamera.closeCamera` | 入站 | 未实现 | 未实现 | 仅占位。待接入关闭识别相机。 |
| `handcamera.enableNotify` | 入站 | 未实现 | 未实现 | 仅占位。待接入配置识别结果通知。 |
| `handcamera.onGesture` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发送手势识别结果。 |
| `handcamera.onGestureV2` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发送新版手势识别结果。 |
| `handcamera.onPosition` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发送位置坐标。 |
| `handcamera.onPositionV2` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发送新版位置坐标。 |

### bcmpet

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `bcmpet.setEmotionConfig` | 入站 | 未实现 | 未实现 | 仅占位。待接入设置表情配置。 |
| `bcmpet.loadAssets` | 入站 | 未实现 | 未实现 | 仅占位。待接入加载资源。 |
| `bcmpet.show` | 入站 | 未实现 | 未实现 | 仅占位。待接入显示宠物。 |
| `bcmpet.hide` | 入站 | 未实现 | 未实现 | 仅占位。待接入隐藏宠物。 |
| `bcmpet.chatStart` | 入站 | 未实现 | 未实现 | 仅占位。待接入开始对话。 |
| `bcmpet.chatPlayAudio` | 入站 | 未实现 | 未实现 | 仅占位。待接入播放对话音频。 |
| `bcmpet.chatEnd` | 入站 | 未实现 | 未实现 | 仅占位。待接入结束对话。 |
| `bcmpet.setKeywordConfig` | 入站 | 未实现 | 未实现 | 仅占位。待接入配置关键词识别。 |
| `bcmpet.hearStart` | 入站 | 未实现 | 未实现 | 仅占位。待接入开始监听关键词。 |
| `bcmpet.hearStop` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止监听关键词。 |
| `bcmpet.exit` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知宠物退出。 |
| `bcmpet.chatEvent` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知对话退出。 |
| `bcmpet.chatEventV2` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入发送新版对话事件。 |
| `bcmpet.onHearKeyword` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知命中关键词。 |
| `bcmpet.onHearKeywordTimeout` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知监听超时。 |

### audioStream

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `audioStream.openSocket` | 入站 | 未实现 | 未实现 | 仅占位。待接入打开音频流连接。 |
| `audioStream.sendMessage` | 入站 | 未实现 | 未实现 | 仅占位。待接入发送消息。 |
| `audioStream.closeSocket` | 入站 | 未实现 | 未实现 | 仅占位。待接入关闭连接。 |
| `audioStream.playAudio` | 入站 | 未实现 | 未实现 | 仅占位。待接入按任务播放音频。 |
| `audioStream.playAudioCache` | 入站 | 未实现 | 未实现 | 仅占位。待接入播放缓存音频。 |
| `audioStream.stopAudio` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止音频播放。 |
| `audioStream.stopTask` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止指定任务。 |
| `audioStream.stopAllTasks` | 入站 | 未实现 | 未实现 | 仅占位。待接入停止所有任务。 |
| `audioStream.onChatMessage` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知对话连接或流状态。 |
| `audioStream.onPlayerMessage` | 出站 | 未实现 | 未实现 | 仅通用发送入口。待接入通知播放器状态。 |

### common

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `common.getCourseInfo` | 入站 | 未实现 | 未实现 | 正式宿主可以传入 KnWorkContext.courseInfo。示例没有课程数据源，当前页面仍提示未接入。 |
| `common.getNewWorkMode` | 入站 | 部分实现 | 部分实现 | 从宿主教学模式读取 body.newWorkMode。普通 Demo 为 false，课堂动态切换待接入。 |
| `common.getToolsPageVisible` | 入站 | 部分实现 | 部分实现 | 返回本轮宿主前后台状态，未覆盖多窗口遮挡等可见性差异。 |

### python

| 方法 | 方向 | Android | iOS | 已有行为与缺口 |
| --- | --- | --- | --- | --- |
| `python.asyncPostMessage` | 入站 | 未实现 | 未实现 | 仅占位。待接入历史异步消息占位。 |
| `python.postMessage` | 入站 | 未实现 | 未实现 | 仅占位。待接入历史同步消息占位。 |

## 更新约定

新增或更改方法时，先对照 [ToolJsApiCatalog](../toolbridge/src/commonMain/kotlin/com/jdcr/toolbridge/api/ToolJsApiCatalog.kt) 和旧调用方，补充返回值、拒绝、取消、重试及资源结束的证据。随后更新本表、[旧版索引](JSAPI旧版索引.md)、[验证记录](维护与验证.md)及对应功能域样例。只有通过相应行为验收，才能提升状态。
