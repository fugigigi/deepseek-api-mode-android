# 安全策略 / Security Policy

## 报告漏洞

请**不要**在公开 Issue 里描述安全漏洞。请使用 GitHub 的私密漏洞报告：在仓库的 **Security** 页点 **Report a vulnerability**。

报告里请写明受影响的版本、复现步骤和影响范围。**不要附上真实的 API Key、账号信息或对话内容。**

## 敏感数据说明

- API Key 用 Android Keystore（AES-GCM）加密，保存在 App 私有的 `noBackupFilesDir` 下，只发往 `api.deepseek.com`。输入 Key 的对话框设置了 `FLAG_SECURE`，并禁止自动填充。
- API 会话保存在同一私有目录的 SQLite 里，不参与系统备份。
- 构建用的签名证书和密码不在仓库里。自己构建时，默认在 `build/` 下生成本地证书，该目录已被 git 忽略。

## Reporting a vulnerability

Do not open a public issue. Use GitHub's private reporting (**Security → Report a vulnerability**). Never include real API keys, account details, or conversation content.
