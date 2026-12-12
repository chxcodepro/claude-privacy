# Claude Hook

面向 Claude Android 与 Claude Duet 的 SukiSU Ultra 模块与 LSPosed Hook，提供公网 IPv4 启动核验、应用内隐私替身配置和本地诊断日志。设置界面跟随系统明暗主题。

**支持 `com.anthropic.claude` 与 `com.anthropic.aibo`** · 已对 Claude **1.261113.19 / 1.261117.19 / 1.261120.19 / 1.261124.19 / 1.261127.19 / 1.261201.19 / 1.261205.13 / 1.261210.19** 和 Claude Duet **1.261125.9** 完成 APK 接口静态检查。

当前版本 **v0.2.1 / Hook versionCode 23** 适配 Claude **1.261210.19** 的默认配置。请保持「Sift 指纹」开启、「阻止 Play Integrity」关闭。新版 Sift 仅使用 Java 层上报域名阻断，旧版的逐字段替换和 DeviceReport 配置接口在新样本中未找到。升级前请查看[两版 APK 对比与保护范围](docs/APK-1.261210.19.md)和 [Claude 保护说明](docs/CLAUDE-PROTECTION.md)。

[下载 ZIP](https://github.com/chxcodepro/claude-privacy/releases) · [更新记录](CHANGELOG.zh.md) · [问题反馈](https://github.com/chxcodepro/claude-privacy/issues)

> [!WARNING]
> 当前为开发构建。守护恢复异常仍需现场日志定位，目标手机的日志保存流程尚待验证。部分采集拦截可能影响登录、绑卡、语音或推送；建议保留原配置备份。

## 目录

- [主要功能](#主要功能)
- [运行要求](#运行要求)
- [安装与首次配置](#安装与首次配置)
- [更新已有安装](#更新已有安装)
- [迁移到新设备](#迁移到新设备)
- [使用与故障排查](#使用与故障排查)
- [卸载与恢复](#卸载与恢复)
- [从源码构建](#从源码构建)
- [验证记录与反馈](#验证记录与反馈)
- [友情链接](#友情链接)

## 主要功能

- **Claude 采集保镖**：关闭／观察／熔断三种模式，默认观察。记录未知设置、属性、CCT 元数据键和动态 DEX 加载；熔断模式先收回联网，再保存信号并结束进程。可逐条信任或撤销信任。
- **Claude 环境保护**：可选固定定位、Wi-Fi／蓝牙与基站信号保护、传感器限制、VPN 标记与接口视图保护；默认关闭。地区预设同时设置定位、时区、语言和 SIM 国家代码，只修改目标进程配置。粗略定位按 3 km 网格处理，不绕过定位授权。
- **独立设备诊断采集保护**：默认隐藏 Android API 返回的应用列表、使用情况和热状态，减少不经过 Sift／Plaid／CCT 编码器的采集；可关闭，不改变真实权限。
- **目标视角与台账**：在伴随应用私有 SQLite 中保留最近 20 次 Claude 进程会话和最多 512 条采集记录，比较已知 CCT 元数据摘要的变化，支持未知信号过滤与 Markdown 导出。不存储原始采集值、聊天或令牌；保护安装状态不等于真机验证结果。上述四项只应用于 Claude。

- **出口核验**：Claude 启动、回到前台或网络变化时核验公网 IPv4。白名单为空时锁定；实测地址精确命中白名单、国家码有效且非中国大陆（CN）后才放行。IPv6 保持拒绝。
- **失败恢复**：后台与换网取消旧核验，网络信息就绪后再探测；临时连接错误自动重试一次。失败页可重新核验，退出会回收联网并结束当前进程。
- **隐私替身**：配置 Android ID、厂商与机型、系统构建、运营商、屏幕尺寸、时区和语言。电池和本机网卡地址逐字段替换仅适用于旧版 Sift。
- **随机设备档案**：生成一组匹配的设备字段与合成构建指纹，先进入草稿，确认保存后固定使用。Android ID 在首次配置时随机生成并保存。
- **时区选择**：支持自定义或按 IP 使用已保存的时区；从离线 IANA 列表按名称、UTC 偏移搜索，例如 `UTC+8`、`UTC-7`。
- **采集拦截**：覆盖适配样本中的 Sift、Plaid、Sentry、Google CCT、WebView 相关信息及部分 Java 遥测网络调用。
- **设备报告拦截**：在包含已识别 DeviceReport 配置的版本中关闭该报告。1.261210.19 未找到旧版 26 项报告接口，仍有独立的新账户设备信息请求，不能据此认定所有设备采集都已停止。
- **统计许可**：包含 `Anthropic-Client-Analytics` 的请求固定发送 `refused`，其他请求头与业务请求保持原样。KYC 身份验证沿用应用原流程。
- **Play Integrity 可选拦截**：默认关闭。Claude 1.261210.19 不支持此项，开启会锁定启动。此前支持该选项的应用版本仍可能受登录或支付限制。
- **出口守护**：查看运行状态、手动启动守护，按核验进程回收临时放行。临时 IPv4 例外由守护续租，距上次续租 8 秒后在内核中到期。
- **本地诊断**：记录启动、心跳、退出、锁状态和核验阶段，可导出 TXT。导出排除配置原文、实际替身值、完整公网 IP、登录信息和聊天内容。
- **配置迁移**：导出或导入完整 JSON 配置，沿用 IP 白名单、时区、语言、Android ID、设备替身和全部开关。
- **更新后自动识别**：从当前 APK 的协议名称和字段键定位接口，适应混淆类名变化。Claude 版本号变化本身不会触发锁定。

两款应用共用白名单与替身设置，各自维护防火墙链、核验状态和进程租约。设置页展示最近更新的应用核验状态；「出口守护」检查当前用户已安装的两款应用，启动操作会为它们分别恢复守护。Duet 样本包含 Sift 与 CCT；Plaid 替身适用于含该 SDK 的 Claude。

## 运行要求

| 项目      | 要求                                                                               |
| --------- | ---------------------------------------------------------------------------------- |
| Android   | Android 12L / API 32 及以上，满足 Hook APK 的最低 SDK 要求                         |
| Root      | SukiSU Ultra；为 `Claude Hook` 授予 Root 权限                                      |
| Hook 框架 | LSPosed 已启用，将使用的 Claude／Claude Duet 加入后壳作用域                        |
| 应用      | 包名 `com.anthropic.claude` 或 `com.anthropic.aibo`，按当前 APK 的接口结构自动识别 |
| 网络      | 手机应用级 VPN 或软路由；当前节点应可连接 `claude.ai:443`                          |
| 系统能力  | 内核支持 iptables `time` 匹配；设置页自动预检使用系统 `curl`                       |

已记录的真机环境为 OnePlus PJZ110。未来采集协议或原生路径变化仍需审计；已开启保护的接口识别缺失、歧义或字段契约错误时，模块锁定联网并记录原因。详细结果见[验证记录](docs/VERIFICATION.md)。

## 安装与首次配置

1. 从 [Releases](https://github.com/chxcodepro/claude-privacy/releases) 的 **Assets** 下载 `claude-privacy-<版本>-dev.zip`，在 SukiSU Ultra 中安装并重启手机。
2. 打开模块 WebUI，点击 **安装 Claude Hook**。
3. 在 SukiSU Ultra → 超级用户中，为 `Claude Hook`（`dev.chx.claudeprivacy`）开启 Root；在 LSPosed 中启用该后壳，勾选使用的 Claude 和／或 Claude Duet。
4. 回到模块 WebUI，点击 **检查 Root 授权**。
5. 获取并确认出口 IPv4，或手动输入允许的公网 IPv4，添加后进入主界面调整隐私替身。
6. 从桌面打开 Claude，查看启动核验。地址符合允许条件后显示对勾，再进入应用。

> [!TIP]
> 下载 Assets 中的模块 ZIP。GitHub 自动提供的 **Source code (zip)** 用于查看源码。

## 更新已有安装

1. 在模块设置中点击 **检查更新**，或从 [Releases](https://github.com/chxcodepro/claude-privacy/releases) 下载开发版 ZIP。
2. 在 SukiSU Ultra 中覆盖安装模块并重启。
3. 回到模块设置，按提示点击 **更新 Hook**，升级到 `versionCode` **23**。使用 Duet 时在 LSPosed 中补勾其作用域。首次从 debug 签名切换到固定发布签名时，先导出配置，再卸载并重装后壳，重新授予 Root 并启用 LSPosed 作用域，详见[签名迁移](docs/SIGNING.md)。
4. 使用 Claude 1.261210.19 时，在「诊断与第三方」确认 **Sift 指纹开启、阻止 Play Integrity 关闭**。强制停止已运行的目标应用，再重新打开并完成核验。

升级保留白名单和替身设置，配置文件位于 `/data/adb/claude_privacy/config.json`。使用相同发布签名的后续版本可覆盖安装后壳，保留其应用数据；更新后可复查 Root 授权和 LSPosed 作用域。

## 迁移到新设备

1. 旧设备打开模块设置，在底部 **配置迁移** 点击 **导出配置**，选择保存位置。
2. 将 `claude-privacy-config.json` 复制到新设备。
3. 新设备安装模块与 Hook 并授予 Root。首次配置的 IPv4 步骤或设置页底部点击 **导入配置**。
4. 选中文件，核对时区、语言与白名单数量，点击 **覆盖并导入**。
5. 重启 Claude／Duet，让进程重新读取替身值并核验当前出口。新设备的公网 IPv4 需符合导入的白名单；出口变化时在设置页确认添加。

文件包含完整白名单、IP 地区与时区映射、语言、替身值和保护开关，请妥善保存。导入采用完整覆盖，Android ID 也沿用原值。Root 授权、LSPosed 作用域与联网放行状态由新设备重新建立。

## 使用与故障排查

### Claude 1.261210.19 启动锁定

查看「访问状态」中的错误详情。若显示缺少逐字段替换接口，请开启 **Sift 指纹**。开启该项后，所有版本的 Claude 和 Duet 都会在域名阻断自检失败时锁定启动，请检查 LSPosed 作用域并导出诊断日志。Java 层阻断只覆盖已知域名的相关调用，应用仍可能在本地采集或暂存数据，原生网络路径需另行验证。

**阻止 Play Integrity** 默认为关闭。新样本的登录和购买数据已改用另一种格式，无法使用旧的过滤接口。若已开启，请关闭后重启应用。升级和导入不会擅自改写已保存的开关。

### 添加允许的公网 IPv4

点击 **刷新出口 IPv4**，查看候选地址和地区后确认添加。设置页优先读取 Claude 的本机实测记录；没有记录时，匿名预检 `claude.ai/cdn-cgi/trace`。实际放行仍以 Claude 进程的启动核验为准。

探测使用独立请求，不复用登录 Cookie、令牌、账号或设备标识，也不向第三方归属地服务提交 IP。**更多**按钮可按需打开 [Net.Coffee](https://ip.net.coffee/claude/) 作对比。

软路由节点应能正常访问 Claude。应用级 VPN 和软路由共用当前入口；显式 Android HTTP/SOCKS 代理会保持锁定。按目标域名分流时，核验结果对应 `claude.ai`，其他服务域名可能走不同出口。

### 设置时区与语言

可选自定义时区，或复用该 IP 保存的时区。国家码只对应一个时区时可离线确定；多时区或未知地区使用可编辑的预设。移除允许 IP 时，会清除该 IP 的专属时区，独立预设保留。

时区和语言显示 **Claude 读回一致** 时，表示应用进程中的读回值与当前配置匹配。聊天中的云端时钟回答可能只提供 UTC；本地替身值请在模块设置中查看。

### 导出守护异常日志

出现 **出口守护未就绪**、退出后重新打开异常等情况时：

1. 在恢复守护或重启前，打开模块设置。
2. 点击状态卡内的 **导出诊断日志**，通过系统文件选择器保存 TXT。
3. 记录复现步骤，将 TXT 附在 [Issue](https://github.com/chxcodepro/claude-privacy/issues) 中。
4. 日志保存后，再尝试 **启动守护** 并重新打开 Claude。

日志在本机生成，Root 日志按 64 KiB 轮转并保留一份旧记录。若提示先更新 Hook，请完成后壳更新再导出。

## 卸载与恢复

- 临时恢复 Claude 原行为：禁用模块及其 LSPosed 作用域，然后重启手机。
- 卸载模块：卸载脚本会移除两款应用的防火墙规则，并尝试卸载 Hook APK。
- 如需保留设置，操作前备份 `/data/adb/claude_privacy/config.json`。

## 从源码构建

需要 **Node.js 24、Vite+、Android SDK 36、JDK 17+ 和 PowerShell**。制作发布包还需从私有备份恢复项目根目录的 `.signing/`；仓库只保存公开证书，详见[发布签名](docs/SIGNING.md)。

```powershell
git clone https://github.com/chxcodepro/claude-privacy.git
cd claude-privacy
vp install
./scripts/package.ps1
```

构建生成的 `artifacts/claude-privacy-0.2.1-dev.zip` 包含 WebUI、Hook APK 和模块脚本。打包脚本仅使用已签名、不可调试的 release Hook APK，签名前校验固定公开证书，缺少私钥或证书不匹配时构建失败。仅开发调试时可在 `hook` 目录运行 `./gradlew.bat :app:assembleDebug`，不需要发布密钥。

### 项目结构

```text
apps/web/       React WebUI 与配置管理
hook/           Kotlin / LSPosed Hook 与桥接后壳
module/         SukiSU 脚本、守护与默认配置
packages/ui/    共享界面组件
scripts/        构建及定向检查脚本
docs/           验证记录与技术资料
```

WebUI 基于 VibeStart CLI 0.1.1 创建的 React SPA。模块布局参考 [KernelSU 模块规范](https://github.com/tiann/KernelSU/blob/main/website/docs/guide/module.md?plain=1)及 [WebUI 文档](https://kernelsu.org/guide/module-webui.html)，Hook 入口使用 LSPosed 支持的 Xposed API 82。

## 验证记录与反馈

APK 接口识别与编码替换的定向检查及历史证据见[验证记录](docs/VERIFICATION.md)。Java 层网络拦截的覆盖范围有限，SDK 原生网络路径、WebView 实际页面以及登录、语音和推送等行为仍需目标设备验证。

当前发行版仍需 Root 与 LSPosed；免 Root 的能力边界与改造方案见[免 Root 可行性分析](docs/ROOTLESS.md)。

提交问题时请附模块版本、Hook 版本、Claude 版本、Android 系统版本、复现步骤及导出的诊断日志。请先检查附件，移除账号、密钥和其他个人信息。

- [提交问题](https://github.com/chxcodepro/claude-privacy/issues)
- [查看更新记录](CHANGELOG.zh.md)

## 友情链接

- [LINUX DO](https://linux.do/)
