# 参与贡献

感谢关注。提 Issue 或 PR 之前，请先看下面几条。

## 提 Issue

- **不要贴 API Key、账号信息或真实对话内容。** 截图前先打码。
- Bug 请写明：安装包版本、手机型号和 Android 版本、操作步骤、预期结果和实际结果。闪退请附上 `adb logcat` 里的崩溃堆栈，并删掉其中的个人信息。
- 本项目只适配 DeepSeek Android 2.8.0（297）。适配新版本的请求欢迎提出，但请不要上传官方 APK 或反编译出的代码。

## 开发环境

Windows x64、PowerShell 7.4+、Python 3。

```powershell
pwsh -File scripts/Setup-Tools.ps1   # 下载并校验工具链到 tools/
pwsh -File scripts/Test-Core.ps1     # 不需要官方 APK 的测试
```

完整构建需要把官方 2.8.0 APK 放到 `input/deepseek-2.8.0.apk`：

```powershell
pwsh -File scripts/Build-ApiMode.ps1
```

架构、注入点和宿主约定见 [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md)。

## 提交 PR 前

- `scripts/Test-Core.ps1` 必须通过，CI 也会运行它。涉及胶水层（`src/Apk2*.java`）或补丁脚本的改动，请在本地运行 `scripts/Build-ApiMode.ps1`，并在真机上验证相关界面。PR 里请写明测了哪些场景。
- 新逻辑尽量放在 `src/local/apk2/apimode/` 下的可移植类里，并补 JVM 测试。可移植类不能引用 `android.*` 或宿主的混淆类。
- **不要提交** 官方 APK、解包或反编译出的 smali/Java、宿主资源、截图里的真实对话，也不要提交签名证书或密码。
- 测试数据必须是合成的。
- 新增的宿主类引用要加入 `scripts/Test-ApiMode.ps1` 的 `$hostClasses` 列表。补丁锚点必须在方法内唯一匹配。
- 修改设置页（`src/Apk2Settings.java`）前，先读开发说明里的「写法约束」。
- 改动价格表（`src/local/apk2/apimode/Pricing.java`）时，请注明官方文档的日期和链接，并同步修改网页版。
- 更新 [CHANGELOG.md](CHANGELOG.md) 的 Unreleased 一节。

## 提交信息

建议使用简短的英文祈使句，例如 `Fix new chat in a local API session`。一个 PR 只做一件事。

## 许可

提交贡献即表示你同意按本项目的 [MIT 许可证](LICENSE) 授权你的代码。
