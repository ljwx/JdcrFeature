# JdcrFeature

应用首页有两个独立入口，「KN 作品调试」和「流式会话实验」。

## ToolBridge · KN 编辑器

**继续上次开发，先读[开发交接](docs/开发交接.md)。** 文档记录当前可用操作、验证边界、依赖版本和下一步。另见 [Demo 快速开始](toolbridge/README.md)、[Wiki 导航](docs/文档导航.md)、[JSAPI 实现状态](docs/JSAPI实现状态.md)。

工程配置需要相邻的 `../JdcrWebView`，其中 `jdcrhybrid` 和 `hybrid-compose` 通过 Gradle 复合构建接入。JDCR 设备库通过本地 Maven 仓库解析，详见[工程准备](docs/接入指南.md#工程准备)。

## 流式会话实验

这个 Android 示例演示怎样让一个前台页面串行发送 PCM 与文本，并在页面离开后归还麦克风。它保留在实验工程中，不进入默认 SDK 组合。示例传输端只在进程内计数，音频和文本均不保存、不上传。流式会话示例没有服务端或网络协议。

## 运行

需要 JDK 17、Android SDK 37.1 和同批次 `2026.12.20.1` 的本地 Maven 产物，包括 Android 录音器传递使用的 jdcrlog 与 DevBase。默认目录为 `../JdcrDependencies/sdk-repo`，可用 `-PjdcrRepo` 指向另一份完整的仓库。

```shell
./gradlew :streamchat:testDebugUnitTest :app:assembleDebug
./gradlew -PjdcrRepo=/path/to/sdk-repo :app:installDebug
```

在 Android 设备上打开示例，先选「流式会话实验」，再点击开始录音。授权后再次点击开始，观察音频包数量增长。点击发送测试文本，检查文本计数增加。停止或离开页面后等待已停止，再次开始时计数归零。拒绝授权时不会创建录音会话。

## 流式会话的两个模块

| 模块 | 职责 | 依赖 |
| --- | --- | --- |
| [streamchat](streamchat/src/main/java/com/jdcr/streamchat/StreamChatManager.kt) | 接受宿主提供的采集源与传输端，在一个会话内串行打开、发送、关闭 | `com.github.ljwx.JdcrAudioRecord:audio-core`。公开 API 使用共享 PCM 类型 |
| [app](app/src/main/java/com/jdcr/jdcrfeature/MainActivity.kt) | 申请麦克风权限，创建录音源，显示本地接收计数，管理页面生命周期 | `streamchat` 和 `com.github.jdcr:audiorecord` |

只采集音频时可直接使用录音模块。自有解码流也可以用 `PcmSource` 和 `recordTo` 送入会话，无需录音器和麦克风权限。

## 会话契约

1. 使用麦克风时，由宿主在清单声明并取得 `RECORD_AUDIO`。每次开始前都核对授权。用新的 `StreamChatManager(source, transport)` 创建单次会话。
2. 在页面所属协程中调用 `start()`，该挂起函数在本轮结束并完成清理后返回 `Result<Unit>`。用 `state` 观察启动过程，达到 `JdcrRecordingState.Recording` 后才能发送非空白文本。重复启动同一实例会抛出 `IllegalStateException`。
3. 传输端在 `open` 取得实际采样格式。每次 `sendAudio` 收到一个共享的只读 PCM16 数据包。如果返回后仍需持有或改写样本，请复制数组。收发须支持取消，并由实现设置 I/O 时限。音频和文本共用一把互斥锁，慢文本会延迟音频发送，采集端可能报告队列已满。
4. 打开失败或音频发送失败会结束会话。已经尝试打开的传输端会收到一次 `close(cause)`，因此部分打开也必须能关闭。文本失败由 `sendText` 的调用者处理。传输端回调内部不要等待会话结束或重入发送。
5. 页面离开时调用 `stop()` 请求停止。需要立即复用设备时，在另一个协程中调用 `stopAndAwait()` 等待原会话结束，再核对 `start()` 的结果。外部取消会继续传播。长连接和服务器回执等资源由自定义传输端负责。

## 验证边界

[StreamChatManagerTest](streamchat/src/test/java/com/jdcr/streamchat/StreamChatManagerTest.kt) 用可控的 PCM 源和传输端覆盖重复启动、文本越界、发送失败、页面取消、停止等待在途文本与未授权失败。主机测试无法验证真实麦克风、系统权限弹窗和设备中断。接入外部服务前还需验证协议、时限、隐私提示、断线与重试策略。

## 当前判断与重评条件

**保留为实验工程。** 当前验证的是会话所有权和结束顺序。可从 `StreamChatManager.sendText` 的互斥区追到 `onClose`。当文本还在发送时调用停止，关闭必须等本次发送退出。若一直停在这里，先核对传输实现的取消和超时，避免记录音频与文本内容。

2026-12-20 的五项本地测试通过。其中 `stopWaitsForTextBeforeClosingTransport` 检查关闭顺序，`missingPermissionFailsBeforeTransportOpens` 验证权限失败后仍能追到原始异常，且传输端没有打开。只有接入真实双向协议并明确回执、背压和断连恢复要求后，才值得重评是否独立发布。公共标准见 `JdcrDevelopBase/docs/公共规范/SDK库设计规范.md`。
