# ToolBridge

ToolBridge 是 JdcrFeature 的 KMP/CMP 库，沿用 toolsdk 的网页方法名和调用方向。Android 和 iOS 共用路由、会话协议和自测面板，WebView 由 JdcrWebView 的 `jdcrhybrid` 和 `hybrid-compose` 管理。

[开发交接](../docs/开发交接.md) · [文档导航](../docs/文档导航.md) · [接入指南](../docs/接入指南.md) · [JSAPI 实现状态](../docs/JSAPI实现状态.md) · [架构设计与演进](../docs/架构设计与演进.md)

## 先跑一次 KN

Demo 打开 [探月 KN 在线编辑器](https://tanyue-kn.codemao.cn/editor/)。请使用测试作品。示例没有接入账号登录、保存和上传，确认重载或退出会丢失未保存的修改。

### Android

在 JdcrFeature 根目录用 Android Studio 运行 `app`，或在已连接测试机的环境执行以下命令。开发环境和本地仓库依赖见[接入指南](../docs/接入指南.md)。

```shell
./gradlew :app:installDebug
adb shell am start -n com.jdcr.jdcrfeature/.MainActivity
```

进入「功能演示」→「KN 作品调试」，保留作品 ID `0`，点击「打开 Kn 作品」。编辑器在独立横屏页面打开，默认竖舞台。还可以选择已有 ID、HTTPS 作品文件、课程链接或完整 KN 编辑器链接。完整链接沿用自身参数。

### iOS

在 Apple Silicon Mac 上准备 Xcode 和已启动的 ARM64 iOS 18.5 或更新版本模拟器。仓库根目录执行以下命令。构建脚本只生成应用，安装和启动分别由后两条命令完成。

```shell
bash iosDemo/build.sh
xcrun simctl install booted iosDemo/build/KNCheck.app
xcrun simctl launch booted com.jdcr.feature.kncheck
```

[示例脚本](../iosDemo/build.sh) 通过 `-PknDemo` 加入 [knEditorDemoController()](../iosDemo/src/com/jdcr/toolbridge/ios/KnDemo.kt)，打开新建作品。普通库构建不包含示例页面。正式应用需在自己的 Info.plist 声明使用到的麦克风、相机和蓝牙用途，可参考[示例配置](../iosDemo/Info.plist)。

## 先改一次真实作品

1. 在右侧点紫色对话气泡，从「界面」拖一个「对话」积木到工作区。点积木中的 `Hi`。
2. 在原生输入框改成 `JdcrKN`，点「完成」。等网页校验通过后，积木上的文字应更新。再点一次可以继续编辑。
3. 打开「自测」→「作品修改时间」，检查网页返回的编辑时间。关闭或重载前请留意，当前 Demo 没有保存作品。

两端的表单实现与回包示例见[输入与列表](../docs/输入与列表.md)。普通作品没有课程信息，启动时可能短暂显示 `common.getCourseInfo 暂未接入`。这条提示只对应课程查询。

## 观察双向调用

等待编辑器握手成功。Android 先展开底部「自测」，iOS 直接使用底部按钮。以下操作无需采集音视频或扫描外设。

| 操作 | 观察点 |
| --- | --- |
| 「设备自测」→「列表编辑」 | 从三项中删除一项并完成，网页应报告收到两项。这里使用独立示例数据 |
| 「设备自测」→「会话文件」 | [会话文件](../docs/文件能力.md)写入后读回比对，再删除并检查已不存在 |
| 「设备自测」→「麦克风权限」或「读取剪贴板」 | 前者仅读取授权状态，后者须原生确认，取消时不读取。详见[系统能力](../docs/系统能力.md) |
| 点击「作品修改时间」 | 原生调用 `application.onMessage`，消息名为 `last_work_change_time`。新作品时间为 0 时显示「作品尚未修改」。模拟器 Debug 就绪时还会自动查一次 |
| 「设备自测」→「接口清单」→「发送提示 · dialog.showToast」 | 网页使用当前 DSBridge 请求原生显示「JS 消息已送达」，面板显示方法名和实际回包 |
| 在清单筛选「待接入」，搜索 `python.postMessage` 或 `python.asyncPostMessage`，逐个点击「试调」 | 分别走同步和异步路径。预期 `status=5000`、`code=TOOL_BRIDGE_UNSUPPORTED`，用于检查失败回包 |
| 搜索 `application.saveWork` | 显示「原生 → JS」「只读」。清单不会执行保存 |
| 切回「设备自测」，点击音频或相机的「检查状态」 | 查询本轮占用状态，不会申请权限。点击「返回编辑器」关闭面板，停止本面板发起的录音、回放和扫描，移除照片预览 |

授权后的测试见[设备接入与验收](../docs/设备接入与验收.md)。iOS 扫描需填写服务 UUID。录音仅支持本轮最近一次片段回放，拍照结果会交给当前网页。完整回归步骤见[自测与覆盖清单](../docs/自测与覆盖清单.md)。实际运行平台、已验证项和遗留问题以[维护与验证](../docs/维护与验证.md)为准。

## 判断能否用于业务

- [方法目录](../docs/toolbridge-api-inventory.md)覆盖 19 个命名空间、168 个不同的方法名。[旧版索引](../docs/JSAPI旧版索引.md)用于追溯原始实现。
- 清单「已接入」包含简化实现，「待接入」只有占位回包，「只读」表示由原生发起。按平台判断完整、部分或未实现时，请查 [JSAPI 实现状态](../docs/JSAPI实现状态.md)。
- 正式 KN 接入使用 `KnEditorBindings`，保留 `includePlaceholders=false` 与 `enableTestPanel=false`。Demo 才打开这两个开关。宿主接线、Android 本地 HTML、CMP、日志和新增功能域示例已集中到[接入指南](../docs/接入指南.md)。从旧版迁移前先核对[升级与行为变更](../docs/升级与行为变更.md)。
