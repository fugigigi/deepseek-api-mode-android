# 更新日志

格式参照 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循[语义化版本](https://semver.org/lang/zh-CN/)。宿主固定为 DeepSeek Android 2.8.0（versionCode 297）。

## [Unreleased]

## [1.0.0] - 2026-11-20

首次公开发布。

### Added
- 聊天页工具栏的「API」开关：在原输入框、原消息列表里用自己的 API Key 聊天，支持流式回复、深度思考（低/高/最高）和智能搜索（联网搜索与读链接）。
- 附件：图片、PDF、Word、PPT 等，文档使用图文混排解析；各类型分别检查大小上限。
- 重新生成、编辑任意提问、切换分支、停止与继续生成。搜索回复的续写会另起一个回合。
- 从官方对话导入当前分支后接着聊。长对话按 token 预算只带最近若干轮，并在确认框里提示。
- 付费确认框显示上下文 token 和「预计最多约 ¥x」，完成提示显示「本条约 ¥x」。
- 每条提问附带 `latest_reminder`（日期与星期）。
- 设置 → API 模式：Key（Keystore 加密）、余额、模型、思考强度、输出上限、每次确认、侧边栏显示方式、本地会话管理。
- 本地会话显示在侧边栏，可以改名、置顶、删除。删除时一并删除上传到 API 账号的附件，失败的可以在设置页重试。
- 构建脚本：固定版本的工具链下载与校验、宿主 APK 哈希校验、锚点唯一性检查、宿主引用核对，签名证书从环境变量读取。

[Unreleased]: https://github.com/wbxs2077/deepseek-api-mode-android/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/wbxs2077/deepseek-api-mode-android/releases/tag/v1.0.0
