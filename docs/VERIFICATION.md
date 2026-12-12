# 验证记录

本文件保留各版本的验证结果和早期修复依据。当前使用说明见 [README](../README.md)，版本变化见[更新记录](../CHANGELOG.zh.md)。

## v0.2.1 与 Claude 1.261210.19

使用本地两份 APK 回归。v0.2.0 通过 1.261205.13 的检查后，在 1.261210.19 上报错 `Required privacy interface missing: DEVICE`。两版的字段、权限、界面文案及保护范围见[样本对比](APK-1.261210.19.md)。失败记录保存在 `artifacts/claude-26121019-red.xml`。

Hook 23 的 debug 和 release 各 32 项 JVM 测试通过，无跳过。旧样本保留逐字段序列化器和可选项的接口断言。新样本已改为紧凑字段表，测试改为核对字段、实例数量、上报地址，以及缺少域名阻断或开启不兼容选项时的拒绝行为。两份样本都核对统计许可头和 DeviceReport 配置识别结果与原始 DEX 是否一致。未运行 Duet 原始样本。

另复现了只换 APK 样本时 Gradle 沿用旧测试报告的问题。将三个可选 APK 声明为测试输入后，先提供上版，再增加新版，两次均不强制重跑，JUnit 报告分别包含一份、两份样本。完整构建和重复检查记录在 `artifacts/claude-26121019-full-gradle.txt`、`claude-26121019-cache-prior.txt`、`claude-26121019-cache-both.txt`。

`vp run ready` 通过格式、lint、类型检查、17 项前端单元测试、8 项 Chromium E2E 和生产构建。新增设置预览回归先复现旧版误导性提示，再验证修复。未改动任何 E2E 断言。Hook 健康检查、诊断日志与 WebView 定向脚本通过。

Android SDK 在线清单请求超时等待，使用项目内缓存离线执行 `scripts/package.ps1` 完成打包。ZIP 中的 22 个文件均与模块源文件、默认配置、WebUI 构建及 release APK 一致。已核对模块 versionCode 29、更新地址、Hook versionCode 23 和不可调试标记，`apksigner` 验证通过且证书与[固定发布证书](SIGNING.md)一致。日志位于 `artifacts/claude-26121019-ready.txt`、`claude-26121019-package.txt`、`claude-26121019-zip-check.txt` 和 `claude-26121019-hook-signature.txt`。

没有在手机上安装或运行。静态契约测试不覆盖 LSPosed 实际注入、域名阻断自检、原生网络、应用缓存及真实业务流程。所有目标版本在「Sift 指纹」开启且阻断自检失败时都会锁定启动，旧版 Claude 和 Duet 也需真机复核。

## v0.2.0：Claude 采集保镖、环境保护和台账

`vp run ready` 通过：格式、lint、类型检查、16 项前端单元测试、8 项 Chromium E2E 和生产构建。新增旅程覆盖地区预设、熔断模式、保护开关保存／重载、关闭恢复，以及保存其他区域时保留未提交的保护草稿且不覆盖已保存语言。已有 E2E 断言没有修改或放宽。

Hook debug / release 各 32 项 JVM 测试通过，均无跳过；实际 `Claude_1.261205.13_apks.apk` 参与既有协议契约测试。新增逻辑检查未知信号的模式与信任、定位网格边界、稳定 Wi-Fi 替身、旧配置与非法值、报表脱敏及断网／记录／退出的异常顺序。发布 APK 使用固定证书，`:app:assembleRelease` 与 `scripts/package.ps1` 通过。

`scripts/check-hook-health.sh` 验证 Android `content call` 的台账 JSON 包装与空响应拒绝；`scripts/check-diagnostics.sh` 的原有脱敏与轮转检查通过。`git diff --check` 通过。检查过程和输出位于项目内 `artifacts/ready-validation.txt`、`protection-release-validation.txt`、`package-validation.txt`。测试缓存、Gradle 用户目录、Android 用户目录和临时文件均使用项目内路径。

以 1280 px 与 390 px 视口检查新增表单和台账预览空状态。独立界面复核发现的草稿丢失、信任保存失败无局部反馈两项已修正并复核；原生台账内容、信任／撤销、文件导出没有伪造运行数据来替代验收。

用户本次明确暂缓测试机验证。新增 Android Hook 的实际注入、OEM API 差异、定位权限／回调、蓝牙和传感器业务影响、SQLite 跨进程读写、熔断真实断网、系统文件选择器，以及登录／语音／支付仍待真机检查。当前环境保护为 Java / Android API 层，覆盖边界见 [Claude 保护说明](CLAUDE-PROTECTION.md)。

## v0.1.25：Claude 1.261205.13 适配

对项目内 `Claude_1.261205.13_apks.apk` 调用生产识别器。旧代码的实际 APK 测试先复现 `PREPARE` 缺失；抽象 Task 和 `long / int` 参数两项 JVM 回归也先失败再通过。修复后的默认路径唯一识别四个 wire 目标、DeviceReport 配置与统计许可头，可选路径唯一识别三个 Integrity SDK 入口和五个 token 载体。详细签名、硬件报告门禁与样本摘要见 [APK 审查](APK-1.261205.13.md)。本次未取得上一版原始 APK，旧版本兼容依据为既有静态记录和具体 Task 回归用例。

Hook 的 debug、release 两个变体各 25 项 JVM 测试通过，实际 APK 用例没有跳过；`assembleRelease` 与发布包构建通过。`vp run ready` 全部通过：WebUI 格式、lint、类型检查、12 项单元测试、6 项 E2E 和生产构建通过；WebView 语言、时区与夏令时定向检查也通过。

首次完整检查发现两项脚手架测试仍断言 `on Vite+.` 和已移除的手动主题按钮。经用户明确批准，将其改为首页显示 Claude Hook 与安装引导，以及系统明暗主题切换前后、刷新后的实际行为；未改动产品界面或其他 E2E 断言。最终模块 ZIP 的版本、内嵌 Hook、默认配置、WebUI 与脚本、压缩包完整性和 APK 签名均已复核，构建日志见项目内 `artifacts/web-ready.txt` 与 `artifacts/package-validation.txt`。

修复干净环境构建时 Xposed Maven 仓库 HTTP 522，改用官方 `api.xposed.info`；为包含 Playwright 页面回调的测试 TypeScript 配置补齐 DOM 类型。历史文档及工作区 YAML 只进行格式整理，未修改旧版验证结论。

Hook versionCode 21 使用固定 RSA 3072 发布签名，关闭调试，`apksigner verify` 的证书 SHA-256 与仓库公开证书一致。实际验证缺少密钥时构建失败、证书不匹配时拒绝构建、私有签名文件不可用时 debug 测试仍可运行；恢复私钥后重复发布构建沿用同一证书。最终 ZIP 内嵌的 APK 与已验证 release APK 字节一致，WebUI 与最终构建一致，未包含私钥或密码。定向日志见 `artifacts/release-missing-key.txt`、`release-wrong-certificate.txt`、`debug-without-release-key.txt`、`release-validation.txt`、`release-certificate-check.txt`、`release-web-ready.txt` 与 `release-package.txt`。

LSPosed 注入、DeviceReport 关闭、可选 Integrity 的真实 Task 回调、登录／支付、后台恢复和切网均待目标手机验收。旧 debug 后壳首次迁移到新发布签名需重装，后续相同发布签名可覆盖升级；私钥备份与迁移步骤见[发布签名](SIGNING.md)。容器路线仅完成[可行性分析](ROOTLESS.md)，尚未进行容器实测。

## v0.1.24：Claude 1.261201.19 兼容性记录

对本地 `Claude_1.261201.19_apks.apk`（`com.anthropic.claude`，versionCode `26120119`）调用当前 Hook 编译输出中的 `findPrivacyTargets`，分别扫描默认与启用 Play Integrity 的路径。四个 wire 目标、DeviceReport 配置及统计头接口均唯一定位；可选路径继续唯一识别三个 SDK 入口和五个 token 载体。

原始 DEX 复核序列化单例、descriptor 字段名称／数量接口、结构编码入口、CCT 上下文、报告配置的两个布尔值和一个字符串，以及 Integrity Task 的构造与失败完成签名。报告入口 `h12.r.F` 在申请挑战 token 和采集之前检查配置门禁。Manifest 权限声明、Sift 设备／状态字段和 DeviceFacts 字段对比记录见 [APK 审查](APK-1.261201.19.md)。

模块 ZIP 版本为 v0.1.24，Hook 沿用 v0.1.23 / versionCode 19。完成构建、包内容与文档改动审查，未运行自动化测试。ADB 当前无设备，LSPosed 注入、后台长驻恢复、切网及登录／支付流程待目标手机验收。

## v0.1.23：后台恢复与统计许可

改动审查覆盖每轮核验的 DNS／HTTPS／Future 取消、取消前后注册工作、当前轮次与前台及 Network 检查、网络链路回调、临时错误的一次重试，以及退出先回收再结束进程。白名单、地区、证书、守护与隐私接口失败保持拒绝；手动重试重新读取当前配置。回归用例已补充，本次未执行自动化测试。

当前生产识别器在 Claude 26112719 唯一定位统计头接口 `h85.l.H(String, String)`，26112419 的对应目标为空，既有保护目标继续匹配。替换只针对大小写不敏感的 `Anthropic-Client-Analytics` 键，值固定为 `refused`，其他头值保持原样。原始证据为 `D:/project/apk-filter/artifacts/claude-26112719-analytics-dex.txt` 与 `claude-*-recovery-targets.txt`。

Hook 与定向用例编译完成。原生失败页的预览 APK 已构建，本机模拟器运行环境缺少依赖，页面显示与交互验收保留到真机。目标手机当前未连接，后台长驻后恢复、快速切网、连续重新核验、退出冷启动、LSPosed 中的统计头覆盖日志，以及登录／支付流程待真机验收。

## v0.1.22：Claude 1.261127.19 兼容性记录

对本地 `Claude_1.261127.19_apks.apk`（`com.anthropic.claude`，versionCode `26112719`）调用当前 Hook 编译输出中的 `findPrivacyTargets`，四个 wire 目标、新设备报告配置、三个 Play Integrity SDK 入口和五个 token 载体均唯一定位。原始 DEX 复核序列化单例、descriptor、编码接口、CCT 上下文、报告配置对象与 Integrity Task 完成签名，满足现有适配契约。

权限声明和 DeviceFacts 的 26 项字段与 26112419 相同。新增统计许可请求头、KYC 响应字段及检查类型的内容和证据见 [APK 审查](APK-1.261127.19.md)。模块发布为 v0.1.22，Hook 逻辑、配置与 Hook versionCode 18 沿用 v0.1.21。

Hook APK 与 WebUI 构建成功，模块 ZIP 的版本、安装脚本、后壳、WebUI 和默认配置均已检查；Hook 保持 versionCode 18，Play Integrity 默认关闭。本次进行 APK 静态检查与改动审查，未运行自动化测试。ADB 未连接设备，LSPosed 注入、设备报告关闭日志、时区读回、前后台出口核验及登录／支付行为待真机验收。

## v0.1.20：可选 Play Integrity 拦截

实际 DEX 中，三个 SDK 入口各唯一命中，五个应用 token 载体均能按协议字段定位：

| 样本            | Classic 申请 | Standard 预热 | Standard 请求 |
| --------------- | ------------ | ------------- | ------------- |
| Claude 26112019 | `dl0.d.a`    | `dl0.l.a`     | `dl0.o.b`     |
| Claude 26112419 | `n76.f.B`    | `n76.p.B`     | `n76.s.C`     |
| Duet 26112509   | `u60.d.a`    | `u60.l.a`     | `u60.q.b`     |

五个载体为 `VerifyGoogleMobileRequest`、`VerifyGoogleRequest`、`VerifyMagicLinkRequest`、`ClientAttestation` 与 `PurchaseAttestation`。静态签名确认 Classic／预热返回的 Task 有无参构造器及唯一的 `(Exception) -> void` 完成方法，异步请求有唯一完成源字段及 `(Exception) -> boolean` 方法。证据位于 `D:/project/apk-filter/artifacts/*-integrity-targets.txt` 与 `*-integrity-contracts.txt`。

默认配置与旧配置缺省处理均关闭该项，关闭时不安装 SDK Hook 或过滤 token。变更审查覆盖失败完成、字段级省略、OAuth 字段保留、风险确认与导入时的缺省／显式开启。测试用例已更新，本次未运行自动化测试；真机注入、关闭后恢复及登录／支付接受结果待验收。

## v0.1.19：配置导出与导入

改动审查覆盖完整 JSON 配置保留、16 KiB 读取边界、字段与开关校验、导入确认、取消处理、两目标租约回收与原子保存，以及返回 WebUI 的表单刷新。系统选择器返回和 Activity 状态重建保留待写入的配置快照。

已检查首次配置中的迁移入口、正常设置页底部布局、390 px 手机宽度的按钮与反馈。浏览器预览在原生通道不可用时显示明确提示，未模拟设备文件读写。按本次要求未运行自动化测试；Hook 与 WebUI 通过构建。目标手机上的保存位置选择、读取旧设备文件、取消与导入确认流程待真机验收。

## v0.1.18：Claude 26112419 与 Duet 26112509

新增权限对比、硬件报告、设备属性证明和协议目标记录在 [APK 审查](APK-1.261124.19.md)。原始 DEX 确认新报告配置 `h00.g` 唯一命中，三个配置字段对应 `h00.h` 的两个布尔值与一个字符串；报告入口在挑战请求与采集任务之前检查这些值。Duet 的 descriptor 与编码方法签名满足现有编码替换契约。

改动代码审查覆盖包名作用域、桥接调用者、独立防火墙与租约、旧路径保留、配置关闭及失败锁定。按本次要求未运行测试；回归用例随代码更新。Hook APK 与模块 ZIP 由项目构建脚本生成。真机 LSPosed 生效、两应用并行状态、设备报告停止以及登录／支付业务结果待验收。

## v0.1.17：兼容 Claude 1.261120.19

对 `Claude_1.261120.19.apks`（versionCode `26112019`）用 v0.1.16 的同一识别函数复查，四个保护目标仍各自唯一命中：

| 协议目标                              | 26111319                                                         | 26111719 | 26112019 |
| ------------------------------------- | ---------------------------------------------------------------- | -------- | -------- |
| Sift AndroidDeviceProperties 序列化器 | `gt0`                                                            | `d30.d`  | `u30.d`  |
| Sift AndroidAppState 序列化器         | `eo0`                                                            | `d30.a`  | `u30.a`  |
| Plaid DeviceMetadata 序列化器         | `com.plaid.internal.networking.model.DeviceMetadata$$serializer` | 同左     | 同左     |
| CCT LogEvent 编码器                   | `v04`                                                            | `ng0.h`  | `lh0.h`  |

受保护字段键集合与 26111719 逐项相同（DEVICE 17 键、STATE 9 键、Plaid 10 键），`getDescriptor()`、静态自类型单例、`serialize(Lqr0/d;Ljava/lang/Object;)V` 与 CCT 唯一 `(Ljava/lang/Object;Ljava/lang/Object;)V` 入口均满足适配器契约。只有混淆类名随 R8 重新分配而移动，运行期按协议名称与字段键解析，因此 `WireTarget` 标记集、`wireReplacements` 与 Hook 二进制（versionCode 14）都无需改动。

新包仍有一处本模块不覆盖的采集面：`device_app_settings_v0`、`device_app_usage_v0`、`device_status_v0` 三个设备诊断工具，读取已装应用清单、各应用权限状态、使用时长/夜间活动/通知量/流量与电池热状态。它们不经过 Sift／Plaid／CCT 三处编码边界，现有拦截策略不会作用于这些工具结果。

检查方式：apktool 3.0.3 全量反编译后，按 `WireTarget.markers` 在 smali 中复现 `findWireTargets` 的取值规则（`<clinit>`，以及序列化器类的 `<init>`／`getDescriptor` 字符串常量），对 26111719 跑同一脚本可复现 `d30.d`／`d30.a`／`ng0.h`，与下方 v0.1.16 记录一致。

## v0.1.16：按包名启用与编码接口识别

直接读取两份实际 APK 的 DEX，项目内同一识别函数获得下列目标，无应用版本号分支：

| 协议目标                              | Claude 26111319                                                  | Claude 26111719 |
| ------------------------------------- | ---------------------------------------------------------------- | --------------- |
| Sift AndroidDeviceProperties 序列化器 | `gt0`                                                            | `d30.d`         |
| Sift AndroidAppState 序列化器         | `eo0`                                                            | `d30.a`         |
| Plaid DeviceMetadata 序列化器         | `com.plaid.internal.networking.model.DeviceMetadata$$serializer` | 同左            |
| CCT LogEvent 编码器                   | `v04`                                                            | `ng0.h`         |

检查同时确认：序列化单例、方法签名、descriptor 的字段名称/数量读取接口、结构编码入口，以及 CCT 上下文和字段描述符均满足适配器契约。JVM 中的编码器检查覆盖字段重排、混淆方法名、整数参数顺序、CCT 链式调用、独立开关、未选择字段透传，以及异常传播。

新包 JADX 输出有部分解码错误；上述识别和接口检查使用 dexlib2 直接读取原始 DEX，不依赖这些 Java 输出。扫描耗时的主机记录仅反映静态检查过程。

手机当前未连接。目标进程中的扫描耗时、LSPosed 注入、实际生效读回、首次启动和划掉后台后的核验仍待真机验证。既有出口守护异常也保留现场日志排查项。

## v0.1.15 开发版

- 构建、日志脱敏与轮转检查、状态恢复和导出入口的定向检查已通过。
- 已检查移动尺寸下的明暗界面，以及日志导出失败提示与重试入口。
- 守护实际退出原因仍待现场日志确认；目标手机的系统文件选择器保存流程尚待验证。

## 待真机验收

0.1.8 Hook 已在 PJZ110 实测：空白名单下启动 Claude 会显示阻断页，要求先添加允许的公网 IPv4。

需要在目标 SukiSU Ultra／LSPosed 环境检查：首次解锁后的桥接准备、Claude 进程的同域名出口、VPN 分流、前后台切换、Android WebView 的时区与语言、SDK 原生网络路径，以及登录、语音、推送等功能。Java DNS／URL 拦截覆盖不到原生网络栈。Sift／Plaid／FCM 阻断可能影响登录、绑卡或推送。调试 APK 使用本机 debug 签名。

## 0.1.4 修复与自检

- 「网络状态」开启后，Google CCT 序列化时省略网络信息字段，包含网络类型和移动子类型；系统网络状态不变。
- WebView 的默认日期格式也使用所选语言，明确指定的语言和时区照常保留。`node scripts/check-webview-profile.mjs` 验证 JavaScript 的语言、时区、夏令时及显式选项。
- 可用 `adb logcat -d -s ClaudePrivacyAudit:I` 查看 Hook 自检。`verified` 表示进程内读回匹配；`cctFixture` 是未发送的 CCT 测试对象，`cctQueuedEvent` 是实际事件的序列化前读回；`webviewDocumentStart=registered` 表示脚本已注册。`javaBlock:*` 只检查 Java 连接对象是否被拒绝，未发出探测请求，也不覆盖 SDK 的原生网络路径。日志不写入替身或真实设备标识。

2026-11-18，PJZ110 上覆盖安装 Hook 0.1.4，保留原 SukiSU ZIP 和配置。Claude 放行并读回 `America/Los_Angeles`。语言、厂商和机型等设备字段、构建指纹、ABI、运营商及 Sentry 三项选项读回匹配；电量和本机 IP 的事件对象也通过。CCT 测试对象与一次实际事件均读回空网络信息。已启用的遥测域名通过 Java 连接对象拦截检查。期间 Android ID 开关关闭；屏幕尺寸、应用包可见性、WebView 实际页面和 SDK 原生上报未取得运行样本。

## 0.1.3 修复

刷新出口在设置页完成，不启动 Claude，不写入时区，也不改白名单。模块使用手机上的系统 curl 强制 IPv4；未提供系统 curl 的设备仍可手动添加地址。Hook APK 沿用 0.1.2。

## 0.1.2 修复

PJZ110 上的 0.1.1 会在 Hook 启动 `su` 失败时显示 `Bundle[{}]`。新版本会区分 Hook 无法运行 `su`、空响应及其他检查错误。只有 Hook 进程实际取得 UID 0 才会继续检测 Claude 出口。

## 0.1.1 修复

- 使用当前 Android 用户下的显式 Activity 入口，读取启动命令中的实际错误。
- 将 DNS 与 IP 时区请求移出应用主线程；允许 VPN Fake-IP DNS 地址参与探测，并一次提交完整的 IPv4 探测规则。
- 通过受控 URI 授权让 Claude 能发现桥接组件，检查 Hook root 通道；详细错误回传设置页。
- 刷新显示等待状态、结果与超时，识别旧 Hook 并提示更新。回到设置页后保留刚完成的测量值。

Android 的[主线程联网异常](https://developer.android.com/reference/android/os/NetworkOnMainThreadException)与[自动包可见性](https://developer.android.com/training/package-visibility/automatic)文档说明了这两处运行条件。
