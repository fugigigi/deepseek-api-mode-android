# DeepSeek Android API Mode (unofficial)

[![CI](https://github.com/wbxs2077/deepseek-api-mode-android/actions/workflows/ci.yml/badge.svg)](https://github.com/wbxs2077/deepseek-api-mode-android/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

[中文](README.md) · [Disclaimer](DISCLAIMER.md) · [Development notes (Chinese)](docs/DEVELOPMENT.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)

> **Unofficial, for learning and discussion only. Not affiliated with DeepSeek.** The DeepSeek app is the property of its rights holder. If you are a rights holder and object, open an issue and the content will be removed.

This project adds an "API mode" to the DeepSeek Android app 2.8.0. You stay in the original app: the same chat screen, input box and message list. In API mode the conversation is sent to your own [DeepSeek Platform](https://platform.deepseek.com/) API key and billed to your API balance. A new "API mode" page in the app's Settings manages the key, model and local conversations.

The UI is in Chinese. A browser counterpart is at [deepseek-api-mode-web](https://github.com/wbxs2077/deepseek-api-mode-web).

## Features

- An "API" chip in the composer toolbar; the screen and its actions stay the same as the original app
- Streaming, reasoning with selectable effort, smart search (web search and URL reading)
- Attachments (images, PDF, Word, PowerPoint) with layout-aware document parsing
- Regenerate, edit any question, switch branches, stop and continue
- Continue an existing official conversation. Long histories are trimmed to the most recent turns.
- The paid-send dialog shows the estimated context size and an estimated cost for the current context; the actual cost appears after each reply
- Key stored with Android Keystore encryption, balance query, output limit, local sessions in the drawer

## Download

Prebuilt APKs with SHA-256 checksums are on the [Releases](https://github.com/wbxs2077/deepseek-api-mode-android/releases) page.

- The APK is a modified build of the official DeepSeek 2.8.0 app, re-signed with this project's key. **It is not an official release.**
- Because the signature differs, uninstall the official app first. Your cloud chat history remains after you sign in again.
- WeChat sign-in reports a signature mismatch; use another sign-in method. No login or signature checks are modified.

## Build it yourself

You need Windows x64, PowerShell 7.4+ and Python 3.

```powershell
pwsh -File scripts/Setup-Tools.ps1     # pinned JDK, apktool, Android build-tools/platform, org.json (SHA-256 verified)
# put the official DeepSeek 2.8.0 (versionCode 297) APK at input/deepseek-2.8.0.apk
pwsh -File scripts/Build-ApiMode.ps1   # output: dist/deepseek-api-mode-<version>.apk
pwsh -File scripts/Test-Core.ps1       # tests that do not need the official APK
```

The build verifies the host APK's SHA-256 (`489FF75C…4DCE4`). This repository does not contain or distribute the official APK. A local signing key is created at `build/debug.p12` on the first build. To use your own key, set `APK_KEYSTORE`, `APK_KEYSTORE_PASS` and `APK_KEY_ALIAS`.

## Privacy

The API key stays on the device, encrypted with Android Keystore, and is only sent to `api.deepseek.com`. API conversations live in the app's no-backup directory. When you continue a chat, the selected history, your new message and any attachments are sent to the DeepSeek open API (`api.deepseek.com`), and attachments are uploaded to your API account. Your official chat history is left as it is; API mode never writes to it. There is no telemetry.

## License

The source code and scripts in this repository are released under the [MIT License](LICENSE), © 2026 wbxs2077. The MIT License covers only the original code here. It does **not** cover the DeepSeek app: the APKs on the Releases page contain the official app's code and resources, which belong to their rights holder. "DeepSeek" is a trademark of its owner; this project is not affiliated with or endorsed by DeepSeek.

## Acknowledgements

- The [LINUX DO](https://linux.do) community.
- [apk-reverse](https://linux.do/t/topic/2923820), an Android reverse-engineering skill shared by inliver. Much of the reverse engineering behind this patch was done with its help.
