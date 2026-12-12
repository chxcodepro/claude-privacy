# 固定发布签名

Hook `dev.chx.claudeprivacy` 从 versionCode **21** 开始采用固定发布证书，release 构建关闭调试。签名不改变 Claude 原始 APK，也不改变 Root／LSPosed 的运行要求。模块仍标记为开发构建；发布签名不等于完成真机稳定性验收。

## 固定身份

- 证书主体：`CN=Claude Privacy Release, O=chxcodepro`。
- 算法：RSA 3072 / SHA256withRSA，有效期 10,000 天。
- 证书 SHA-256：`684ce2ac3e2893d442d31110a3dc60e4921c84c36ab9b1a6565697fdd5d545a1`。
- 公开证书：[release-certificate.pem](../hook/release-certificate.pem)。它不含私钥，可以提交到仓库和公开校验。

发布构建的 `verifyReleaseIdentity` 检查私钥条目与此公开证书相同，随后由 Android Gradle Plugin 签名。缺少密钥、缺少密码或身份不匹配时停止，不自动创建替代密钥，也不打包 debug APK。

## 私钥保存和换电脑

项目根目录的 `.signing/` 包含：

| 文件                         | 用途                                                   |
| ---------------------------- | ------------------------------------------------------ |
| `claude-privacy-release.p12` | 固定 PKCS12 私钥库，别名为 `claude-privacy-release`    |
| `release.properties`         | 随机生成的 `storePassword`，同时用于该 PKCS12 私钥条目 |

该目录不属于构建产物，已加入 `.gitignore`，不进入模块 ZIP。本机目录权限限制为当前 Windows 用户与 SYSTEM。请将整个目录备份到你控制的加密存储；不要上传到公开仓库或附在问题报告中。

换电脑或新建工作区时，从备份恢复相同的 `.signing/`，再运行 `scripts/package.ps1`。不要重新生成私钥来代替丢失的原密钥，否则已有发布签名安装不能直接升级。Android 对应用更新的签名一致性要求见[官方签名说明](https://developer.android.com/studio/publish/app-signing)。

## 从旧 debug 后壳迁移

新发布证书与旧 debug 证书不同；本项目未配置证书轮换证明，不能直接覆盖旧后壳。只需迁移本项目的 Hook，不需卸载 Claude。

1. 在模块设置导出完整配置。
2. 卸载旧 **Claude Hook**（`dev.chx.claudeprivacy`），保留 SukiSU 模块和 `/data/adb/claude_privacy/config.json`。
3. 安装新版模块 ZIP，在模块 WebUI 安装随包提供的 Hook。
4. 重新授予 Hook Root 权限，在 LSPosed 启用后壳并勾选 Claude／Duet。
5. 强制停止目标应用后重新打开，确认白名单和替身设置及出口核验。配置缺失时使用备份导入。

后续在同一发布签名下升级 Hook 可覆盖安装。发布私钥丢失后不能从 APK 或公开证书恢复。[Android 更新签名规则](https://developer.android.com/studio/publish/app-signing)

## 构建和校验

制作模块包：

```powershell
./scripts/package.ps1
```

只构建和测试 release Hook：

```powershell
cd hook
./gradlew.bat :app:verifyReleaseIdentity :app:assembleRelease :app:testReleaseUnitTest --console=plain
```

APK 位于 `hook/app/build/outputs/apk/release/app-release.apk`。可用 Android SDK Build Tools 的 `apksigner verify --verbose --print-certs` 检查该文件，证书 SHA-256 应与上文一致；`aapt2 dump badging` 不应列出 `application-debuggable`。

不持有发布密钥的开发者可以使用 `:app:assembleDebug` 与 `:app:testDebugUnitTest`；调试产物不参与模块发布打包。
