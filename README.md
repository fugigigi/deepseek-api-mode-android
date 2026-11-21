# DeepSeek Android API 模式（非官方）

[![CI](https://github.com/wbxs2077/deepseek-api-mode-android/actions/workflows/ci.yml/badge.svg)](https://github.com/wbxs2077/deepseek-api-mode-android/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

[English](README.en.md) · [免责声明](DISCLAIMER.md) · [开发说明](docs/DEVELOPMENT.md) · [更新日志](CHANGELOG.md) · [参与贡献](CONTRIBUTING.md)

> **非官方项目，仅供学习与交流，与 DeepSeek 无关联。** DeepSeek App 的版权归原权利人所有。如有侵权，请通过 Issues 联系，作者会及时删除。使用前请阅读[免责声明](DISCLAIMER.md)。

这个项目给 DeepSeek Android App 2.8.0 加上「API 模式」：不离开原 App，在原聊天页、原输入框和原消息列表里，用你自己的 [DeepSeek 开放平台](https://platform.deepseek.com/) API Key 聊天，按 token 从你的 API 余额计费。在原「设置」里多了一个「API 模式」页面，用来管理 Key、模型和本地会话。

**适用场景：** 官方收紧算力后，旧的长对话无法继续，免费额度也有限制。用 API 模式可以在原界面接着聊。

网页版本见 [deepseek-api-mode-web](https://github.com/wbxs2077/deepseek-api-mode-web)。

## 功能

- 聊天页输入区多一个「API」开关，打开就是 API 模式，界面和操作与原版一致
- 流式回复、深度思考（可选强度）、智能搜索（联网搜索与读链接）
- 附件：图片、PDF、Word、PPT 等，文档用图文混排解析
- 重新生成、编辑任意提问、切换分支、停止与继续生成
- 从官方对话接着聊：导入当前分支，很长的对话会自动只带最近几轮
- 付费确认框显示「上下文约 N token」和「按当前上下文估算约 ¥x」，回复完成后显示「本条约 ¥x」
- 设置页：Key（Android Keystore 加密保存）、余额、模型、思考强度、输出上限、侧边栏显示方式
- 本地 API 会话出现在侧边栏，可改名、置顶、删除。删除会话时，一并删除上传到 API 账号的附件

## 下载安装包

预构建的安装包在 [Releases](https://github.com/wbxs2077/deepseek-api-mode-android/releases)，每个版本都附有 SHA-256 校验值。

**安装前请注意：**

- 安装包基于官方 DeepSeek 2.8.0 修改，并用本项目的证书重新签名，**不是官方发布的版本**，仅供学习交流。
- 签名和官方版不同，所以**不能覆盖安装官方版**，需要先卸载官方版。卸载会清除 App 内的本地缓存，官方聊天记录在云端，重新登录后仍在。
- 由于签名不同，**微信登录会提示签名不一致**。请改用手机号或其他方式登录。本项目没有修改任何登录或签名校验。
- 只支持这一个宿主版本（2.8.0，versionCode 297）。官方 App 更新后，需要等本项目适配新版本。

## 使用

1. 打开 App →「设置」→「API 模式」→「API 密钥」，填入你在开放平台创建的 Key。建议用一个专用、余额有限的 Key。
2. 回到聊天页，点输入框下方工具栏最前面的「API」。再点一次即可切回官方模式。
3. 在空白新对话里打开，就是全新的 API 会话。在已有的官方对话里打开，会导入当前分支作为上下文，接着聊。
4. 每段会话第一次发送时会弹出付费确认框，显示模型、开关、上下文大小和按当前上下文估算的花费。在设置里打开「每次发送都确认」后，每次都会弹。
5. API 会话保存在本机，会显示在侧边栏里（名字前有 `API ·`），也可以在「设置 → API 模式 → 本地会话」里找回。

**关于费用：** 每次发送都会把整段上下文发给 API。确认框里的金额按全部未命中缓存、回复用满输出上限估算，是上限。连续追问时大部分历史会命中缓存，实际一般低得多，以开放平台账单为准。

## 自己构建

需要 Windows x64、[PowerShell 7.4+](https://learn.microsoft.com/powershell/scripting/install/installing-powershell-on-windows) 和 Python 3。

1. **准备工具**：自动下载固定版本的 JDK 21、apktool 3.0.3、Android build-tools 36、Android platform 36 和 org.json，并逐个校验 SHA-256。下载 Android SDK 组件即表示你同意 [Android SDK 许可协议](https://developer.android.com/studio/terms)。

   ```powershell
   pwsh -File scripts/Setup-Tools.ps1
   ```

2. **准备官方安装包**：从官方渠道获取 DeepSeek Android **2.8.0（versionCode 297）** 的 APK，放到 `input/deepseek-2.8.0.apk`。构建脚本会校验它的 SHA-256 是否为：

   ```
   489FF75C6DEBFCE94FCB247595969B71314522C736B11548EB27C845A5F4DCE4
   ```

   本仓库不包含、也不提供官方 APK。

3. **构建**：

   ```powershell
   pwsh -File scripts/Build-ApiMode.ps1
   ```

   产物在 `dist/deepseek-api-mode-<版本>.apk`，同目录有 `SHA256SUMS.txt`。

**签名：** 默认会在 `build/debug.p12` 生成一个本地签名证书，以后的构建都复用它。要用自己的证书，设置环境变量 `APK_KEYSTORE`（PKCS#12 文件）、`APK_KEYSTORE_PASS` 和 `APK_KEY_ALIAS` 即可。请保管好所用的证书：Android 只接受同一证书签名的更新。

**只跑不需要官方 APK 的测试：**

```powershell
pwsh -File scripts/Test-Core.ps1
```

构建流水线、注入点和宿主约定见[开发说明](docs/DEVELOPMENT.md)。

## 隐私

- API Key 只保存在本机，用 Android Keystore 加密，只发往 `api.deepseek.com`。输入 Key 的对话框禁止截屏和自动填充。
- API 会话保存在 App 私有目录（`noBackupFilesDir`），不参与系统备份。
- 从官方对话导入时只复制文字，不保留官方文件 ID。续聊时，选中的历史、新问题和附件会发送到 DeepSeek 开放 API（`api.deepseek.com`），附件会上传到你的 API 账户。官网的聊天记录保持原样，API 模式不会往里写入内容。
- 本项目没有任何统计或遥测。

## 已知限制

- 只适配 DeepSeek Android 2.8.0（297）。
- 联网搜索没有原版的搜索卡片：搜索进度以斜体文字显示，引用作为「参考来源」链接附在回复末尾。
- 不支持朗读和点赞点踩。从官方对话导入时，官方历史里的附件无法取回，会提示跳过。
- 上下文按估算的 token 计算，附件解析出的内容无法预先计量。超长对话只发送最近若干轮。

## 参与贡献

欢迎提 Issue 和 PR，请先读 [CONTRIBUTING.md](CONTRIBUTING.md)。**提 Issue 时不要贴 API Key、账号信息或真实对话内容。** 安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

## 许可证

本仓库的源代码和脚本以 [MIT](LICENSE) 许可证发布，© 2026 wbxs2077。

MIT 许可证只覆盖本仓库的原创代码，**不覆盖 DeepSeek App 本身**。Releases 中的安装包包含官方 App 的代码和资源，这些内容的版权归原权利人所有，不适用 MIT 许可证。「DeepSeek」是其权利人的商标，本项目与 DeepSeek 没有关联，也未获其认可。

## 致谢

- [LINUX DO](https://linux.do) 社区。
- 佬友 inliver 分享的安卓逆向 skill [apk-reverse](https://linux.do/t/topic/2923820)。魔改官方 App 时的逆向工作，很大程度上是靠它完成的。
